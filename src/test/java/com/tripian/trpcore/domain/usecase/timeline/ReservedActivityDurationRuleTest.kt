package com.tripian.trpcore.domain.usecase.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReservedActivityDurationRuleTest {

    @Test
    fun knownMinutesIsNullForNullDuration() {
        assertNull(ReservedActivityDuration.knownMinutes(null))
    }

    @Test
    fun knownMinutesIsNullForZeroDuration() {
        assertNull(ReservedActivityDuration.knownMinutes(0.0))
    }

    @Test
    fun knownMinutesIsNullForNegativeDuration() {
        assertNull(ReservedActivityDuration.knownMinutes(-1.0))
    }

    @Test
    fun knownMinutesReturnsPositiveDuration() {
        assertEquals(90, ReservedActivityDuration.knownMinutes(90.0))
    }

    @Test
    fun endTimeIsClampedToLastMinuteWhenDurationCrossesMidnight() {
        assertEquals("23:59", ReservedActivityDuration.endTime("22:00", 180.0))
    }

    @Test
    fun endTimeAddsDurationWithinTheDay() {
        assertEquals("11:30", ReservedActivityDuration.endTime("10:00", 90.0))
    }

    @Test
    fun endTimeIsClampedWhenDurationEndsAfterLastMinute() {
        assertEquals("23:59", ReservedActivityDuration.endTime("23:00", 120.0))
    }

    @Test
    fun endTimeIsClampedForMultiDayDuration() {
        assertEquals("23:59", ReservedActivityDuration.endTime("10:00", 1500.0))
    }

    @Test
    fun endTimeStaysAtLastMinuteWhenStartIsLastMinute() {
        assertEquals("23:59", ReservedActivityDuration.endTime("23:59", 30.0))
    }

    @Test
    fun endTimeIsNullForNullZeroOrNegativeDuration() {
        assertNull(ReservedActivityDuration.endTime("10:00", null))
        assertNull(ReservedActivityDuration.endTime("10:00", 0.0))
        assertNull(ReservedActivityDuration.endTime("10:00", -15.0))
    }

    @Test
    fun endTimeTruncatesFractionalDuration() {
        assertEquals("11:30", ReservedActivityDuration.endTime("10:00", 90.7))
    }
}
