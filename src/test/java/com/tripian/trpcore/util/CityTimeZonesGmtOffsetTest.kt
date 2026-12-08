package com.tripian.trpcore.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.Date

class CityTimeZonesGmtOffsetTest {

    private fun day(year: Int, month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(year, month, dayOfMonth, 9, 0)
        }.time

    @Test
    fun positiveWholeHourOffset() {
        assertEquals(" (GMT+3)", CityTimeZones.gmtOffsetSuffix(180))
    }

    @Test
    fun negativeWholeHourOffset() {
        assertEquals(" (GMT-5)", CityTimeZones.gmtOffsetSuffix(-300))
    }

    @Test
    fun halfHourOffsetShowsMinutes() {
        assertEquals(" (GMT+5:30)", CityTimeZones.gmtOffsetSuffix(330))
    }

    @Test
    fun zeroOffsetHasNoSign() {
        assertEquals(" (GMT)", CityTimeZones.gmtOffsetSuffix(0))
    }

    @Test
    fun istanbulIsPlusThree() {
        assertEquals(" (GMT+3)", CityTimeZones.gmtOffsetSuffix("Europe/Istanbul", day(2026, Calendar.JULY, 10)))
    }

    @Test
    fun newYorkWinterIsMinusFive() {
        assertEquals(" (GMT-5)", CityTimeZones.gmtOffsetSuffix("America/New_York", day(2026, Calendar.JANUARY, 15)))
    }

    @Test
    fun newYorkSummerIsMinusFour() {
        assertEquals(" (GMT-4)", CityTimeZones.gmtOffsetSuffix("America/New_York", day(2026, Calendar.JULY, 15)))
    }

    @Test
    fun kolkataIsHalfHourOffset() {
        assertEquals(" (GMT+5:30)", CityTimeZones.gmtOffsetSuffix("Asia/Kolkata", day(2026, Calendar.MARCH, 3)))
    }

    @Test
    fun utcAndGmtAreZero() {
        assertEquals(" (GMT)", CityTimeZones.gmtOffsetSuffix("UTC", day(2026, Calendar.MARCH, 3)))
        assertEquals(" (GMT)", CityTimeZones.gmtOffsetSuffix("GMT", day(2026, Calendar.MARCH, 3)))
    }

    @Test
    fun londonWinterIsZero() {
        assertEquals(" (GMT)", CityTimeZones.gmtOffsetSuffix("Europe/London", day(2026, Calendar.JANUARY, 10)))
    }

    @Test
    fun madridFollowsDaylightSaving() {
        assertEquals(" (GMT+1)", CityTimeZones.gmtOffsetSuffix("Europe/Madrid", day(2026, Calendar.JANUARY, 10)))
        assertEquals(" (GMT+2)", CityTimeZones.gmtOffsetSuffix("Europe/Madrid", day(2026, Calendar.JULY, 10)))
    }

    @Test
    fun blankOrNullZoneIsNull() {
        assertNull(CityTimeZones.gmtOffsetSuffix(null, day(2026, Calendar.JULY, 10)))
        assertNull(CityTimeZones.gmtOffsetSuffix("", day(2026, Calendar.JULY, 10)))
        assertNull(CityTimeZones.gmtOffsetSuffix("   ", day(2026, Calendar.JULY, 10)))
    }

    @Test
    fun unrecognisedZoneIsNull() {
        assertNull(CityTimeZones.gmtOffsetSuffix("Not/AZone", day(2026, Calendar.JULY, 10)))
    }

    @Test
    fun madridOffsetChangesOnTheSpringForwardDay() {
        assertEquals(" (GMT+1)", CityTimeZones.gmtOffsetSuffix("Europe/Madrid", day(2026, Calendar.MARCH, 28)))
        assertEquals(" (GMT+2)", CityTimeZones.gmtOffsetSuffix("Europe/Madrid", day(2026, Calendar.MARCH, 29)))
    }

    @Test
    fun newYorkOffsetChangesOnTheSpringForwardDay() {
        assertEquals(" (GMT-5)", CityTimeZones.gmtOffsetSuffix("America/New_York", day(2026, Calendar.MARCH, 7)))
        assertEquals(" (GMT-4)", CityTimeZones.gmtOffsetSuffix("America/New_York", day(2026, Calendar.MARCH, 8)))
    }
}
