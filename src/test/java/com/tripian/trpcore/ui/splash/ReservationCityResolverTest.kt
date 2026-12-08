package com.tripian.trpcore.ui.splash

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins down how a host reservation's city is chosen from the product city and the zone city. */
class ReservationCityResolverTest {

    private val cities = mapOf(1 to "Rome", 2 to "Paris", 3 to "Madrid")

    private class ZoneProbe(private val lookup: ZoneCityLookup) {
        var calls = 0
        val provider: suspend () -> ZoneCityLookup = {
            calls++
            lookup
        }
    }

    private fun resolve(
        productCityId: Int?,
        zone: ZoneProbe,
        cityListLoaded: Boolean = true,
        list: Map<Int, String> = cities
    ) = runBlocking {
        ReservationCityResolver.resolve(productCityId, cityListLoaded, { list[it] }, zone.provider)
    }

    private fun resolution(cityId: Int?, city: String?, unresolved: Boolean = false) =
        ReservationCityResolver.Resolution(cityId, city, unresolved)

    @Test
    fun testNullProductCityUsesResolvedZoneCity() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(2))
        assertEquals(resolution(2, "Paris"), resolve(null, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testZeroProductCityUsesResolvedZoneCity() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(3))
        assertEquals(resolution(3, "Madrid"), resolve(0, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testNullProductCityKeepsZoneCityMissingFromList() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(99))
        assertEquals(resolution(99, null), resolve(null, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testNullProductCityAsksZoneEvenWhenListNotLoaded() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(99))
        assertEquals(resolution(99, null), resolve(null, zone, cityListLoaded = false))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testNullProductCityWithNoMatchIsEmpty() {
        val zone = ZoneProbe(ZoneCityLookup.NoMatch)
        assertEquals(resolution(null, null), resolve(null, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testZeroProductCityWithNoMatchIsEmpty() {
        val zone = ZoneProbe(ZoneCityLookup.NoMatch)
        assertEquals(resolution(null, null), resolve(0, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testNullProductCityWithTransientFailureIsUnresolved() {
        val zone = ZoneProbe(ZoneCityLookup.TransientFailure)
        assertEquals(resolution(null, null, unresolved = true), resolve(null, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testProductCityInListWinsWithoutAskingZone() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(2))
        assertEquals(resolution(1, "Rome"), resolve(1, zone))
        assertEquals(0, zone.calls)
    }

    @Test
    fun testProductCityMissingWithListNotLoadedIsUnresolvedWithoutAskingZone() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(2))
        assertEquals(resolution(null, null, unresolved = true), resolve(99, zone, cityListLoaded = false))
        assertEquals(0, zone.calls)
    }

    @Test
    fun testMissingProductCityFallsBackToZoneCityInList() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(2))
        assertEquals(resolution(2, "Paris"), resolve(99, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testMissingProductCityKeptWhenZoneCityNotInList() {
        val zone = ZoneProbe(ZoneCityLookup.Resolved(98))
        assertEquals(resolution(99, null), resolve(99, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testMissingProductCityKeptOnNoMatch() {
        val zone = ZoneProbe(ZoneCityLookup.NoMatch)
        assertEquals(resolution(99, null), resolve(99, zone))
        assertEquals(1, zone.calls)
    }

    @Test
    fun testMissingProductCityWithTransientFailureIsUnresolved() {
        val zone = ZoneProbe(ZoneCityLookup.TransientFailure)
        assertEquals(resolution(null, null, unresolved = true), resolve(99, zone))
        assertEquals(1, zone.calls)
    }
}
