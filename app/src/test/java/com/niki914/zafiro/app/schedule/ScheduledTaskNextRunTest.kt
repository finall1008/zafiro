package com.niki914.zafiro.app.schedule

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduledTaskNextRunTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()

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
}
