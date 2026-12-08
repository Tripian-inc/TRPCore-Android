package com.tripian.trpcore.util

import com.tripian.trpcore.domain.model.timeline.AddPlanTimeRules
import com.tripian.trpcore.util.extensions.flexibleWindowFor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Device zone is +03 while the city zone is GMT-5, so the city date trails the device date. */
class CityClockDayTest {

    private lateinit var originalZone: TimeZone
    private lateinit var cityNow: Calendar

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        val instant = Calendar.getInstance(TimeZone.getTimeZone("Europe/Istanbul")).apply {
            clear()
            set(2026, Calendar.MARCH, 10, 2, 0, 0)
        }.timeInMillis
        cityNow = Calendar.getInstance(TimeZone.getTimeZone("America/Bogota")).apply { timeInMillis = instant }
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun deviceDay(month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(2026, month, dayOfMonth, 0, 0, 0)
        }.time

    private val march8 get() = deviceDay(Calendar.MARCH, 8)
    private val march9 get() = deviceDay(Calendar.MARCH, 9)
    private val march10 get() = deviceDay(Calendar.MARCH, 10)

    @Test
    fun cityClockIsOneDayBehindDevice() {
        assertEquals(9, cityNow.get(Calendar.DAY_OF_MONTH))
        assertEquals(18, cityNow.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun cityDateIsToday() {
        assertTrue(CityTimeZones.isDayToday(march9, cityNow))
    }

    @Test
    fun deviceDateIsNotToday() {
        assertFalse(CityTimeZones.isDayToday(march10, cityNow))
    }

    @Test
    fun cityTodayIsNotPast() {
        assertFalse(CityTimeZones.isDayInPast(march9, cityNow))
    }

    @Test
    fun dayBeforeCityTodayIsPast() {
        assertTrue(CityTimeZones.isDayInPast(march8, cityNow))
    }

    @Test
    fun isDayTodayByZoneIdUsesCityClock() {
        assertEquals(
            CityTimeZones.isDayToday(march9, CityTimeZones.nowInZone("America/Bogota")),
            CityTimeZones.isDayToday(march9, "America/Bogota")
        )
    }

    private fun index(days: List<Date>, requested: Int) = CityTimeZones.initialSelectableDayIndex(
        days,
        requested,
        { CityTimeZones.isDayInPast(it, cityNow) },
        { CityTimeZones.isDayToday(it, cityNow) }
    )

    @Test
    fun requestedIndexKeptWhenNotPast() {
        assertEquals(2, index(listOf(march8, march9, march10), 2))
    }

    @Test
    fun pastRequestedIndexMovesToTodayIndex() {
        assertEquals(1, index(listOf(march8, march9, march10), 0))
    }

    @Test
    fun withoutTodayPicksFirstNonPastDay() {
        val march11 = deviceDay(Calendar.MARCH, 11)
        val march12 = deviceDay(Calendar.MARCH, 12)
        assertEquals(1, CityTimeZones.initialSelectableDayIndex(
            listOf(march8, march11, march12), 0,
            { CityTimeZones.isDayInPast(it, cityNow) }, { false }
        ))
    }

    @Test
    fun allPastFallsBackToLastIndex() {
        assertEquals(1, CityTimeZones.initialSelectableDayIndex(
            listOf(deviceDay(Calendar.MARCH, 6), march8), 0, { true }, { false }
        ))
    }

    @Test
    fun emptyListReturnsRequestedIndex() {
        assertEquals(0, CityTimeZones.initialSelectableDayIndex(emptyList(), 0, { true }, { false }))
    }

    @Test
    fun outOfRangeRequestedIndexIsReturnedAsIs() {
        assertEquals(5, CityTimeZones.initialSelectableDayIndex(listOf(march9), 5, { true }, { true }))
    }

    @Test
    fun apiDateOfCityTodayIsToday() {
        assertTrue(CityTimeZones.isApiDateToday("2026-03-09", cityNow))
    }

    @Test
    fun apiDateOfDeviceDateIsNotToday() {
        assertFalse(CityTimeZones.isApiDateToday("2026-03-10", cityNow))
    }

    @Test
    fun flexibleWindowForToday() {
        assertEquals("23:59" to "23:59", flexibleWindowFor(true))
    }

    @Test
    fun flexibleWindowForOtherDay() {
        assertEquals("00:00" to "23:59", flexibleWindowFor(false))
    }

    @Test
    fun startBeforeCityNowIsInPast() {
        assertTrue(AddPlanTimeRules.isStartInPast(march9, "17:00", cityNow))
    }

    @Test
    fun startAfterCityNowIsNotInPast() {
        assertFalse(AddPlanTimeRules.isStartInPast(march9, "19:00", cityNow))
    }

    @Test
    fun futureDayStartIsNotInPast() {
        assertFalse(AddPlanTimeRules.isStartInPast(march10, "01:00", cityNow))
    }

    @Test
    fun nullDayIsNotInPast() {
        assertFalse(AddPlanTimeRules.isStartInPast(null, "17:00", cityNow))
    }
}
