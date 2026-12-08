package com.tripian.trpcore.ui.timeline.activity

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class ResolveAddedDayIndexTest {

    private lateinit var originalZone: TimeZone

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun at(day: Int, hour: Int, minute: Int = 0): Date =
        Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.JUNE, day, hour, minute, 0)
        }.time

    private fun tripDays() = listOf(at(14, 0), at(15, 0), at(16, 0))

    @Test
    fun matchesTripDayIgnoringTimeOfDay() {
        assertEquals(1, resolveAddedDayIndex(tripDays(), at(15, 23, 59), -1))
        assertEquals(1, resolveAddedDayIndex(tripDays(), at(15, 0, 1), -1))
    }

    @Test
    fun matchesFirstAndLastDay() {
        assertEquals(0, resolveAddedDayIndex(tripDays(), at(14, 12), -1))
        assertEquals(2, resolveAddedDayIndex(tripDays(), at(16, 18), -1))
    }

    @Test
    fun returnsFallbackWhenDateIsNotATripDay() {
        assertEquals(7, resolveAddedDayIndex(tripDays(), at(20, 10), 7))
    }

    @Test
    fun returnsFallbackForEmptyList() {
        assertEquals(3, resolveAddedDayIndex(emptyList(), at(15, 10), 3))
    }
}
