package com.tripian.trpcore.util

import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Pins per-day zone resolution and its effect on the add-plan initial day pick, with the device zone fixed to UTC. */
class CityTimeZonesZoneForDayTest {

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

    private fun day(month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(2026, month, dayOfMonth, 0, 0, 0)
        }.time

    private fun city(id: Int, zone: String?): City {
        val zoneJson = zone?.let { ",\"timezone\":\"$it\"" }.orEmpty()
        return Gson().fromJson("{\"id\":$id$zoneJson}", City::class.java)
    }

    private val june15 get() = day(Calendar.JUNE, 15)
    private val june16 get() = day(Calendar.JUNE, 16)

    @Test
    fun mapEntryWinsOverFallbackCity() {
        val fallback = city(9101, "Asia/Tokyo")
        CityTimeZones.register(listOf(fallback))
        val zone = CityTimeZones.zoneForDay(june15, mapOf("2026-06-15" to "America/Bogota"), fallback)
        assertEquals("America/Bogota", zone)
    }

    @Test
    fun mapMissUsesRegisteredZoneOfFallbackCity() {
        CityTimeZones.register(listOf(city(9102, "Asia/Tokyo")))
        val fallback = city(9102, "Europe/Paris")
        val zone = CityTimeZones.zoneForDay(june15, mapOf("2026-06-16" to "America/Bogota"), fallback)
        assertEquals("Asia/Tokyo", zone)
    }

    @Test
    fun mapMissWithUnregisteredCityUsesCityTimezone() {
        val fallback = city(9103, "Europe/Paris")
        assertEquals("Europe/Paris", CityTimeZones.zoneForDay(june15, emptyMap(), fallback))
    }

    @Test
    fun mapMissWithoutAnyZoneReturnsNull() {
        assertNull(CityTimeZones.zoneForDay(june15, emptyMap(), city(9104, null)))
    }

    @Test
    fun nullFallbackAndMapMissReturnsNull() {
        assertNull(CityTimeZones.zoneForDay(june15, emptyMap(), null))
    }

    private fun nowIn(zoneId: String?): Calendar {
        val instant = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.JUNE, 15, 20, 0, 0)
        }.timeInMillis
        return Calendar.getInstance(TimeZone.getTimeZone(zoneId ?: "UTC")).apply { timeInMillis = instant }
    }

    private fun initialIndex(requested: Int, zonesByDay: Map<String, String>, fallback: City?): Int {
        val days = listOf(june15, june16)
        return CityTimeZones.initialSelectableDayIndex(
            days,
            requested,
            { CityTimeZones.isDayInPast(it, nowIn(CityTimeZones.zoneForDay(it, zonesByDay, fallback))) },
            { CityTimeZones.isDayToday(it, nowIn(CityTimeZones.zoneForDay(it, zonesByDay, fallback))) }
        )
    }

    @Test
    fun singleEastZoneMovesInitialPickToNextDay() {
        val tokyo = city(9105, "Asia/Tokyo")
        assertEquals(1, initialIndex(0, emptyMap(), tokyo))
    }

    @Test
    fun singleWestZoneKeepsRequestedDay() {
        val bogota = city(9106, "America/Bogota")
        assertEquals(0, initialIndex(0, emptyMap(), bogota))
    }

    @Test
    fun perDayZonesJudgeRequestedDayInItsOwnZone() {
        val tokyo = city(9107, "Asia/Tokyo")
        val zones = mapOf("2026-06-15" to "America/Bogota", "2026-06-16" to "Asia/Tokyo")
        assertEquals(0, initialIndex(0, zones, tokyo))
        assertEquals(1, initialIndex(0, emptyMap(), tokyo))
    }

    @Test
    fun perDayZoneEastOnRequestedDayPicksNextDay() {
        val bogota = city(9108, "America/Bogota")
        val zones = mapOf("2026-06-15" to "Asia/Tokyo", "2026-06-16" to "America/Bogota")
        assertEquals(1, initialIndex(0, zones, bogota))
        assertEquals(0, initialIndex(0, emptyMap(), bogota))
    }
}
