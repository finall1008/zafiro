package com.niki914.zafiro.app.schedule

import com.niki914.zafiro.app.ui.model.ScheduleRepeat
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsViewModel.Companion.normalizeTime
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsViewModel.Companion.parseDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduledTaskFormParsingTest {

    @Test
    fun normalizesTime() {
        assertEquals("08:30", normalizeTime("8:30"))
        assertEquals("23:05", normalizeTime(" 23：05 "))
        assertNull(normalizeTime("24:00"))
        assertNull(normalizeTime("8:5"))
        assertNull(normalizeTime("abc"))
    }

    @Test
    fun parsesDays() {
        assertEquals(listOf(1, 3, 5), parseDays("5,1，3"))
        assertEquals(listOf(1, 2, 3, 4, 5), parseDays("1-5"))
        assertEquals(listOf(2, 6, 7), parseDays("6 7、2"))
        assertNull(parseDays(""))
        assertNull(parseDays("0,8"))
        assertNull(parseDays("5-1"))
    }

    @Test
    fun repeatPresetsRoundTrip() {
        assertEquals(ScheduleRepeat.Daily, ScheduleRepeat.of(emptyList()))
        assertEquals(ScheduleRepeat.Weekdays, ScheduleRepeat.of(listOf(5, 4, 3, 2, 1)))
        assertEquals(ScheduleRepeat.Weekends, ScheduleRepeat.of(listOf(6, 7)))
        assertEquals(ScheduleRepeat.Custom, ScheduleRepeat.of(listOf(1, 3)))
    }
}
