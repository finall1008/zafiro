// 保护：定时任务下次触发时间计算、提前唤醒槽位推进与重复广播/重挂去重；改动时间下界或去重判断会重新引发双触发或误吞延迟任务。
package com.niki914.zafiro.app.schedule

import com.niki914.zafiro.schedule.ScheduledTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduledTaskNextRunTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, sec: Int = 0) =
        ZonedDateTime.of(y, m, d, h, min, sec, 0, zone).toInstant().toEpochMilli()

    private fun dailyMidnightTask(nextRunAt: Long, lastFiredSlotAt: Long? = null) = ScheduledTask(
        id = "7ab5f8d4",
        name = "wallpaper",
        prompt = "sort",
        time = "00:00",
        createdAt = at(2026, 12, 4, 13, 46),
        nextRunAt = nextRunAt,
        lastFiredSlotAt = lastFiredSlotAt,
    )

    @Test
    fun laterTodayWhenNotYetPassed() {
        // 2026-12-04 是周五
        assertEquals(at(2026, 12, 4, 8, 30), ScheduledTaskManager.nextRun("08:30", emptyList(), at(2026, 12, 4, 7, 0), zone))
    }

    @Test
    fun tomorrowWhenPassed() {
        assertEquals(at(2026, 12, 5, 8, 30), ScheduledTaskManager.nextRun("08:30", emptyList(), at(2026, 12, 4, 9, 0), zone))
    }

    @Test
    fun sameMinuteIsNotRepeated() {
        assertEquals(at(2026, 12, 5, 8, 30), ScheduledTaskManager.nextRun("08:30", emptyList(), at(2026, 12, 4, 8, 30), zone))
    }

    @Test
    fun weekdaysOnlySkipsWeekend() {
        // 周五 09:00 之后、只在周一到周五 → 下周一
        val workdays = listOf(1, 2, 3, 4, 5)
        assertEquals(at(2026, 12, 7, 8, 30), ScheduledTaskManager.nextRun("08:30", workdays, at(2026, 12, 4, 9, 0), zone))
    }

    @Test
    fun singleDayAWeekAhead() {
        // 只在周五，且本周五已过 → 下周五
        assertEquals(at(2026, 12, 11, 8, 30), ScheduledTaskManager.nextRun("08:30", listOf(5), at(2026, 12, 4, 9, 0), zone))
    }

    @Test
    fun earlyFireBeyondMinGapAdvancesToNextDay() {
        val slot = at(2026, 12, 26, 0, 0)
        val task = dailyMidnightTask(nextRunAt = slot)

        val advanced = ScheduledTaskManager.advanceOnFire(
            task = task,
            nowMs = at(2026, 12, 25, 23, 58, 6),
            scheduledAt = slot,
            zone = zone,
        )

        assertNotNull(advanced)
        assertEquals(slot, advanced!!.lastFiredSlotAt)
        assertEquals(at(2026, 12, 27, 0, 0), advanced.nextRunAt)
    }

    @Test
    fun duplicateFireForConsumedSlotIsSkipped() {
        val slot = at(2026, 12, 26, 0, 0)
        val alreadyFired = dailyMidnightTask(
            nextRunAt = at(2026, 12, 27, 0, 0),
            lastFiredSlotAt = slot,
        )

        val second = ScheduledTaskManager.advanceOnFire(
            task = alreadyFired,
            nowMs = at(2026, 12, 26, 0, 3, 6),
            scheduledAt = slot,
            zone = zone,
        )

        assertNull(second)
    }

    @Test
    fun rearmAfterEarlyFireDoesNotRequeueConsumedSlot() {
        val consumedSlot = at(2026, 12, 26, 0, 0)
        val task = dailyMidnightTask(
            nextRunAt = at(2026, 12, 27, 0, 0),
            lastFiredSlotAt = consumedSlot,
        )

        val rearmed = ScheduledTaskManager.rearmTask(
            task = task,
            nowMs = at(2026, 12, 25, 23, 59, 0),
            zone = zone,
        )

        assertEquals(at(2026, 12, 27, 0, 0), rearmed.nextRunAt)
    }

    @Test
    fun delayedFireAfterRearmStillRunsUnconsumedSlot() {
        val unconsumedSlot = at(2026, 12, 26, 0, 0)
        val rearmedBeforeFire = dailyMidnightTask(
            nextRunAt = at(2026, 12, 27, 0, 0),
            lastFiredSlotAt = at(2026, 12, 25, 0, 0),
        )

        val advanced = ScheduledTaskManager.advanceOnFire(
            task = rearmedBeforeFire,
            nowMs = at(2026, 12, 26, 0, 3, 6),
            scheduledAt = unconsumedSlot,
            zone = zone,
        )

        assertNotNull(advanced)
        assertEquals(unconsumedSlot, advanced!!.lastFiredSlotAt)
        assertEquals(at(2026, 12, 27, 0, 0), advanced.nextRunAt)
    }
}
