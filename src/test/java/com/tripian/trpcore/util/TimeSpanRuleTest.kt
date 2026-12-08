package com.tripian.trpcore.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test

class TimeSpanRuleTest {

    private val originalZone: TimeZone = TimeZone.getDefault()

    @After
    fun restoreDefaultZone() {
        TimeZone.setDefault(originalZone)
    }

    private fun withDefaultZone(id: String, block: () -> Unit) {
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        block()
    }

    private val base = 1_700_000_040_000L
    private fun at(minutes: Int, seconds: Int = 0) = Date(base + minutes * 60_000L + seconds * 1000L)
    private fun utcFormat() = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    @Test
    fun blankEndShowsOnlyStart() {
        assertEquals("09:00", TimeSpanRule.label("09:00", null))
        assertEquals("09:00", TimeSpanRule.label("09:00", ""))
        assertEquals("09:00", TimeSpanRule.label("09:00", "  "))
    }

    @Test
    fun equalEndShowsOnlyStart() {
        assertEquals("09:00", TimeSpanRule.label("09:00", "09:00"))
    }

    @Test
    fun differentEndShowsRange() {
        assertEquals("09:00 - 10:30", TimeSpanRule.label("09:00", "10:30"))
    }

    @Test
    fun textUnknownDurationRules() {
        assertTrue(TimeSpanRule.isUnknownDuration("08:00", null))
        assertTrue(TimeSpanRule.isUnknownDuration("08:00", ""))
        assertTrue(TimeSpanRule.isUnknownDuration("08:00", "08:00"))
        assertFalse(TimeSpanRule.isUnknownDuration("08:00", "08:01"))
    }

    @Test
    fun millisUnknownDurationRules() {
        assertTrue(TimeSpanRule.isUnknownDuration(1000L, null))
        assertTrue(TimeSpanRule.isUnknownDuration(base, base))
        assertFalse(TimeSpanRule.isUnknownDuration(base, base + 60_000L))
    }

    @Test
    fun sameMinuteWithDifferentSecondsIsUnknownDuration() {
        assertTrue(TimeSpanRule.isUnknownDuration(at(0, 5), at(0, 50)))
        assertTrue(TimeSpanRule.isUnknownDuration(at(0), null))
        assertFalse(TimeSpanRule.isUnknownDuration(at(0, 50), at(1, 5)))
    }

    @Test
    fun dateLabelShowsOnlyStartForSameMinuteOrNullEnd() {
        val format = utcFormat()
        val start = at(0, 5)
        assertEquals(format.format(start), TimeSpanRule.label(start, at(0, 50), format))
        assertEquals(format.format(start), TimeSpanRule.label(start, null, format))
    }

    @Test
    fun dateLabelShowsRangeForKnownDuration() {
        val format = utcFormat()
        assertEquals("${format.format(at(0))} - ${format.format(at(90))}", TimeSpanRule.label(at(0), at(90), format))
    }

    @Test
    fun endOrStartTextFallsBackToStart() {
        assertEquals("08:00", TimeSpanRule.endOrStart("08:00", null))
        assertEquals("08:00", TimeSpanRule.endOrStart("08:00", " "))
        assertEquals("09:00", TimeSpanRule.endOrStart("08:00", "09:00"))
    }

    @Test
    fun endOrStartDateFallsBackToStart() {
        assertEquals(at(0), TimeSpanRule.endOrStart(at(0), null))
        assertEquals(at(30), TimeSpanRule.endOrStart(at(0), at(30)))
    }

    @Test
    fun twoPointsOverlapOnlyInSameMinute() {
        assertTrue(TimeSpanRule.overlaps(at(0, 5), at(0, 5), at(0, 40), at(0, 40)))
        assertFalse(TimeSpanRule.overlaps(at(0), at(0), at(1), at(1)))
    }

    @Test
    fun knownMinutesOfASpanIsItsWholeMinutes() {
        assertEquals(90, TimeSpanRule.knownMinutes("2026-03-28 10:00", "2026-03-28 11:30"))
    }

    @Test
    fun knownMinutesIgnoresSeconds() {
        assertEquals(90, TimeSpanRule.knownMinutes("2026-03-28 10:00:45", "2026-03-28 11:30:10"))
    }

    @Test
    fun knownMinutesAcceptsTheIsoSeparator() {
        assertEquals(90, TimeSpanRule.knownMinutes("2026-03-28T10:00", "2026-03-28T11:30"))
        assertEquals(90, TimeSpanRule.knownMinutes("2026-03-28T10:00:00", "2026-03-28 11:30:00"))
    }

    @Test
    fun knownMinutesCrossesADayBoundary() {
        assertEquals(150, TimeSpanRule.knownMinutes("2026-03-28 23:00", "2026-03-29 01:30"))
    }

    @Test
    fun knownMinutesCrossesAMonthAndYearBoundary() {
        assertEquals(120, TimeSpanRule.knownMinutes("2026-12-31 23:00", "2027-01-01 01:00"))
        assertEquals(120, TimeSpanRule.knownMinutes("2028-02-29 23:00", "2028-03-01 01:00"))
    }

    @Test
    fun knownMinutesOfAPointIsNull() {
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 10:00", "2026-03-28 10:00"))
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 10:00:00", "2026-03-28 10:00:30"))
    }

    @Test
    fun knownMinutesWithoutEndOrStartIsNull() {
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 10:00", null))
        assertNull(TimeSpanRule.knownMinutes(null, "2026-03-28 10:00"))
        assertNull(TimeSpanRule.knownMinutes(null, null))
    }

    @Test
    fun knownMinutesWithEndBeforeStartIsNull() {
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 11:00", "2026-03-28 10:00"))
    }

    @Test
    fun knownMinutesOfUnparseableValuesIsNull() {
        assertNull(TimeSpanRule.knownMinutes("soon", "2026-03-28 10:00"))
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 10:00", "later"))
        assertNull(TimeSpanRule.knownMinutes("10:00", "11:00"))
        assertNull(TimeSpanRule.knownMinutes("2026-13-28 10:00", "2026-13-28 11:00"))
        assertNull(TimeSpanRule.knownMinutes("2026-03-28 25:00", "2026-03-28 26:00"))
        assertNull(TimeSpanRule.knownMinutes("", ""))
    }

    @Test
    fun knownMinutesIsNotShiftedByDstInBerlin() {
        withDefaultZone("Europe/Berlin") {
            assertEquals(180, TimeSpanRule.knownMinutes("2026-03-29 01:00", "2026-03-29 04:00"))
            assertEquals(180, TimeSpanRule.knownMinutes("2026-10-25 01:00", "2026-10-25 04:00"))
        }
    }

    @Test
    fun knownMinutesIsNotShiftedByDstInNewYork() {
        withDefaultZone("America/New_York") {
            assertEquals(180, TimeSpanRule.knownMinutes("2026-03-08 01:00", "2026-03-08 04:00"))
            assertEquals(180, TimeSpanRule.knownMinutes("2026-11-01 00:00", "2026-11-01 03:00"))
        }
    }

    @Test
    fun endKeepingDurationAddsTheKnownDurationToTheNewStart() {
        assertEquals("12:30", TimeSpanRule.endKeepingDuration(90, "11:00"))
    }

    @Test
    fun endKeepingDurationClampsToTheLastMinuteOfTheDay() {
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(90, "23:00"))
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(90, "23:30"))
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(1500, "10:00"))
    }

    @Test
    fun endKeepingDurationReachingExactlyTheLastMinuteIsNotClamped() {
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(59, "23:00"))
        assertEquals("23:58", TimeSpanRule.endKeepingDuration(58, "23:00"))
    }

    @Test
    fun endKeepingDurationOfALastMinuteStartStaysAPoint() {
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(90, "23:59"))
    }

    @Test
    fun endKeepingDurationWithHugeDurationDoesNotOverflow() {
        assertEquals("23:59", TimeSpanRule.endKeepingDuration(Int.MAX_VALUE, "23:30"))
    }

    @Test
    fun endKeepingDurationOfAnUnknownDurationReturnsTheNewStart() {
        assertEquals("11:00", TimeSpanRule.endKeepingDuration(null, "11:00"))
        assertEquals("11:00", TimeSpanRule.endKeepingDuration(0, "11:00"))
        assertEquals("11:00", TimeSpanRule.endKeepingDuration(-30, "11:00"))
    }

    @Test
    fun endKeepingDurationReturnsAnUnparseableStartAsIs() {
        assertEquals("soon", TimeSpanRule.endKeepingDuration(90, "soon"))
        assertEquals("25:00", TimeSpanRule.endKeepingDuration(90, "25:00"))
    }

    @Test
    fun pointInsideSpanOverlaps() {
        assertTrue(TimeSpanRule.overlaps(at(30), at(30), at(0), at(60)))
        assertTrue(TimeSpanRule.overlaps(at(0), at(60), at(30), at(30)))
    }

    @Test
    fun pointAtSpanStartOverlapsButAtSpanEndDoesNot() {
        assertTrue(TimeSpanRule.overlaps(at(0), at(0), at(0), at(60)))
        assertFalse(TimeSpanRule.overlaps(at(60), at(60), at(0), at(60)))
        assertFalse(TimeSpanRule.overlaps(at(0), at(60), at(60), at(60)))
    }

    @Test
    fun pointOutsideSpanDoesNotOverlap() {
        assertFalse(TimeSpanRule.overlaps(at(-5), at(-5), at(0), at(60)))
        assertFalse(TimeSpanRule.overlaps(at(90), at(90), at(0), at(60)))
    }

    @Test
    fun spansOverlapAsOpenIntervals() {
        assertTrue(TimeSpanRule.overlaps(at(0), at(60), at(30), at(90)))
        assertTrue(TimeSpanRule.overlaps(at(0), at(60), at(10), at(20)))
        assertFalse(TimeSpanRule.overlaps(at(0), at(60), at(60), at(120)))
        assertFalse(TimeSpanRule.overlaps(at(60), at(120), at(0), at(60)))
        assertFalse(TimeSpanRule.overlaps(at(0), at(30), at(60), at(90)))
    }
}
