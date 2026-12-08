package com.tripian.trpcore.domain.model.timeline

import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.util.CityTimeZones
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Pins the day-change and past-start rules of the add plan time step with an injected city clock. */
class AddPlanTimeRulesTest {

    private lateinit var originalZone: TimeZone

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun day(year: Int, month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, dayOfMonth, 12, 0, 0)
        }.time

    private fun clock(zoneId: String, year: Int, month: Int, dayOfMonth: Int, hour: Int, minute: Int): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone(zoneId)).apply {
            clear()
            set(year, month - 1, dayOfMonth, hour, minute, 0)
        }

    private fun cityIn(zoneId: String): City =
        Gson().fromJson("{\"id\":1,\"timezone\":\"$zoneId\"}", City::class.java)

    private val today = day(2026, 6, 15)
    private val now = clock("UTC", 2026, 6, 15, 10, 7)

    @Test
    fun movingToFutureDayKeepsTimes() {
        val result = AddPlanTimeRules.onDayChange(day(2026, 6, 16), "08:00", "12:00", now)
        assertEquals(DayChangeTimeResult.Kept("08:00", "12:00"), result)
    }

    @Test
    fun movingToTodayWithEarlierStartResets() {
        assertEquals(DayChangeTimeResult.Reset, AddPlanTimeRules.onDayChange(today, "09:00", "12:00", now))
    }

    @Test
    fun movingToTodayWithLaterStartKeepsTimes() {
        assertEquals(
            DayChangeTimeResult.Kept("14:00", "18:00"),
            AddPlanTimeRules.onDayChange(today, "14:00", "18:00", now)
        )
    }

    @Test
    fun movingToPastDayResets() {
        assertEquals(DayChangeTimeResult.Reset, AddPlanTimeRules.onDayChange(day(2026, 6, 14), "23:00", "23:30", now))
    }

    @Test
    fun startEqualToFloorResets() {
        assertEquals("10:29", CityTimeZones.minSelectableTimeRounded(today, now))
        assertEquals(DayChangeTimeResult.Reset, AddPlanTimeRules.onDayChange(today, "10:29", "12:00", now))
    }

    @Test
    fun startOneMinuteAfterFloorIsKept() {
        assertEquals(
            DayChangeTimeResult.Kept("10:30", "12:00"),
            AddPlanTimeRules.onDayChange(today, "10:30", "12:00", now)
        )
    }

    @Test
    fun missingStartIsKept() {
        assertEquals(DayChangeTimeResult.Kept(null, "12:00"), AddPlanTimeRules.onDayChange(today, null, "12:00", now))
    }

    @Test
    fun skipsAheadWhenFewerThanFiveMinutesToNextSlot() {
        val nearSlot = clock("UTC", 2026, 6, 15, 10, 27)
        assertEquals("10:59", CityTimeZones.minSelectableTimeRounded(today, nearSlot))
    }

    @Test
    fun sameInstantGivesDifferentResultsPerCityZone() {
        val instant = clock("UTC", 2026, 6, 15, 12, 0).timeInMillis
        val auckland = Calendar.getInstance(TimeZone.getTimeZone("Pacific/Auckland")).apply { timeInMillis = instant }
        val losAngeles = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles")).apply { timeInMillis = instant }

        assertEquals(DayChangeTimeResult.Reset, AddPlanTimeRules.onDayChange(today, "10:00", "12:00", auckland))
        assertEquals(
            DayChangeTimeResult.Kept("10:00", "12:00"),
            AddPlanTimeRules.onDayChange(today, "10:00", "12:00", losAngeles)
        )
    }

    @Test
    fun isStartInPastIsTrueForEarlierTimeToday() {
        assertTrue(AddPlanTimeRules.isStartInPast(today, "09:00", now))
    }

    @Test
    fun isStartInPastIsFalseForLaterTimeToday() {
        assertFalse(AddPlanTimeRules.isStartInPast(today, "11:00", now))
    }

    @Test
    fun isStartInPastIsFalseForFutureDay() {
        assertFalse(AddPlanTimeRules.isStartInPast(day(2026, 6, 16), "00:30", now))
    }

    @Test
    fun isStartInPastIsTrueForPastDay() {
        assertTrue(AddPlanTimeRules.isStartInPast(day(2026, 6, 14), "23:30", now))
    }

    @Test
    fun isStartInPastIsFalseWithoutDay() {
        assertFalse(AddPlanTimeRules.isStartInPast(null, "01:00", now))
    }

    @Test
    fun isStartInPastIsFalseWithoutStartTime() {
        assertFalse(AddPlanTimeRules.isStartInPast(today, null, now))
    }

    @Test
    fun minutesOfParsesValidAndRejectsMalformed() {
        assertEquals(615, CityTimeZones.minutesOf("10:15"))
        assertNull(CityTimeZones.minutesOf(null))
        assertNull(CityTimeZones.minutesOf(""))
        assertNull(CityTimeZones.minutesOf("1015"))
        assertNull(CityTimeZones.minutesOf("ab:cd"))
        assertNull(CityTimeZones.minutesOf("10:"))
    }

    @Test
    fun nowInCityUsesCityTimezoneField() {
        val city = cityIn("Pacific/Auckland")
        assertEquals("Pacific/Auckland", CityTimeZones.nowInCity(city).timeZone.id)
    }

    @Test
    fun canContinueIsBlockedForPastDayStartAndAllowedForFutureDay() {
        val city = cityIn("UTC")
        val coordinate = Coordinate()
        val base = AddPlanData(
            selectedCity = city,
            startingPointLocation = coordinate,
            startTime = "10:00",
            endTime = "12:00",
            travelers = 1
        )
        assertFalse(base.copy(selectedDay = day(2020, 1, 1)).canContinueFromTimeAndTravelers())
        assertTrue(base.copy(selectedDay = day(2099, 1, 1)).canContinueFromTimeAndTravelers())
        assertTrue(base.copy(selectedDay = null).canContinueFromTimeAndTravelers())
    }
}
