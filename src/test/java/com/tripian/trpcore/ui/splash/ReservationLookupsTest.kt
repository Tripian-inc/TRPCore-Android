package com.tripian.trpcore.ui.splash

import com.tripian.one.api.tour.model.TourProduct
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins concurrency, ordering, memoization and the city-list re-placement of [ReservationLookups]. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReservationLookupsTest {

    private fun product(cityId: Int) = TourProduct().apply { this.cityId = cityId }

    private fun found(cityId: Int) = ProductLookupOutcome(product(cityId), failed = false)

    private val cities = mutableMapOf(1 to "Rome", 2 to "Paris")

    private suspend fun resolve(
        requests: List<ReservationLookups.Request>,
        lookupProduct: suspend (String) -> ProductLookupOutcome = { found(1) },
        lookupZone: suspend (String) -> ZoneCityLookup = { ZoneCityLookup.NoMatch },
        awaitRefresh: suspend () -> Unit = {}
    ) = ReservationLookups.resolveAll(
        requests = requests,
        lookupProduct = lookupProduct,
        lookupZone = lookupZone,
        cityListLoaded = { true },
        findCity = { cities[it] },
        awaitCityListRefresh = awaitRefresh
    )

    private fun req(productId: String?, zoneId: String? = null) = ReservationLookups.Request(productId, zoneId)

    @Test
    fun productLookupsRunConcurrently() = runTest(StandardTestDispatcher()) {
        val started = mutableListOf<String>()
        val result = async {
            resolve(listOf(req("a"), req("b"), req("c")), lookupProduct = {
                started += it
                delay(100)
                found(1)
            })
        }
        runCurrent()
        assertEquals(listOf("a", "b", "c"), started)
        result.await()
        assertEquals(100L, currentTime)
    }

    @Test
    fun resultOrderFollowsRequestOrderWhenLaterLookupsFinishFirst() = runTest(StandardTestDispatcher()) {
        val delays = mapOf("a" to 300L, "b" to 200L, "c" to 100L)
        val cityById = mapOf("a" to 1, "b" to 2, "c" to 1)
        val outcomes = resolve(listOf(req("a"), req("b"), req("c")), lookupProduct = {
            delay(delays.getValue(it))
            found(cityById.getValue(it))
        })
        assertEquals(listOf("Rome", "Paris", "Rome"), outcomes.map { it.placement.city })
    }

    @Test
    fun blankOrNullProductIdIsNotLookedUp() = runTest {
        val looked = mutableListOf<String>()
        val outcomes = resolve(listOf(req(null), req(""), req("  ")), lookupProduct = {
            looked += it
            found(1)
        })
        assertTrue(looked.isEmpty())
        assertTrue(outcomes.all { it.lookup == ProductLookupOutcome.NOT_LOOKED_UP })
    }

    @Test
    fun sameZoneIsLookedUpOnce() = runTest(StandardTestDispatcher()) {
        var zoneCalls = 0
        val outcomes = resolve(
            listOf(req("a", "z1"), req("b", "z1"), req("c", "z1")),
            lookupProduct = { found(0) },
            lookupZone = {
                zoneCalls++
                delay(50)
                ZoneCityLookup.Resolved(2)
            }
        )
        assertEquals(1, zoneCalls)
        assertTrue(outcomes.all { it.placement.city == "Paris" })
    }

    @Test
    fun differentZonesAreLookedUpSeparately() = runTest {
        val zones = mutableListOf<String>()
        resolve(listOf(req(null, "z1"), req(null, "z2"), req(null, "z1")), lookupZone = {
            zones += it
            ZoneCityLookup.NoMatch
        })
        assertEquals(listOf("z1", "z2"), zones.sorted())
    }

    @Test
    fun failedLookupOutcomeIsKeptPerItem() = runTest {
        val failed = ProductLookupOutcome(null, failed = true)
        val outcomes = resolve(listOf(req("ok"), req("bad")), lookupProduct = {
            if (it == "bad") failed else found(1)
        })
        assertFalse(outcomes[0].lookup.failed)
        assertEquals(failed, outcomes[1].lookup)
    }

    @Test
    fun cancellationFromALookupPropagatesAndCancelsSiblings() = runTest(StandardTestDispatcher()) {
        val siblingCancelled = CompletableDeferred<Boolean>()
        val result = async {
            runCatching {
                resolve(listOf(req("slow"), req("boom")), lookupProduct = {
                    if (it == "boom") throw CancellationException("stop")
                    try {
                        delay(10_000)
                    } catch (e: CancellationException) {
                        siblingCancelled.complete(true)
                        throw e
                    }
                    found(1)
                })
            }
        }
        runCurrent()
        val failure = result.await().exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertTrue(siblingCancelled.await())
    }

    @Test
    fun cityMissWithSuccessfulRefreshReplacesTheCities() = runTest {
        var refreshCalls = 0
        val outcomes = resolve(
            listOf(req("a")),
            lookupProduct = { found(3) },
            awaitRefresh = {
                refreshCalls++
                cities[3] = "Berlin"
            }
        )
        assertEquals(1, refreshCalls)
        assertEquals("Berlin", outcomes.single().placement.city)
    }

    @Test
    fun failedRefreshLeavesTheFirstPassPlacement() = runTest {
        var awaited = 0
        val outcomes = resolve(listOf(req("a")), lookupProduct = { found(3) }, awaitRefresh = { awaited++ })
        assertEquals(1, awaited)
        assertEquals(null, outcomes.single().placement.city)
        assertEquals(3, outcomes.single().placement.cityId)
    }

    @Test
    fun refreshFinishingBeforeTheLookupsStillPlacesTheMissedCity() = runTest(StandardTestDispatcher()) {
        val slowLookup = CompletableDeferred<Unit>()
        var awaitCalls = 0
        val result = async {
            resolve(
                listOf(req("fast"), req("slow")),
                lookupProduct = {
                    if (it == "slow") slowLookup.await()
                    found(3)
                },
                awaitRefresh = { awaitCalls++ }
            )
        }
        runCurrent()
        cities[3] = "Berlin"
        slowLookup.complete(Unit)
        runCurrent()
        val outcomes = result.await()
        assertEquals(1, awaitCalls)
        assertEquals(listOf("Berlin", "Berlin"), outcomes.map { it.placement.city })
    }

    @Test
    fun refreshFinishingAfterTheLookupsIsWaitedForBeforeReturning() = runTest(StandardTestDispatcher()) {
        val refreshDone = CompletableDeferred<Unit>()
        val result = async {
            resolve(listOf(req("a")), lookupProduct = { found(3) }, awaitRefresh = { refreshDone.await() })
        }
        runCurrent()
        assertFalse(result.isCompleted)
        cities[3] = "Berlin"
        refreshDone.complete(Unit)
        runCurrent()
        assertTrue(result.isCompleted)
        assertEquals("Berlin", result.await().single().placement.city)
    }

    @Test
    fun refreshOutcomesMatchASequentialWaitThenPlace() = runTest(StandardTestDispatcher()) {
        val refreshDone = CompletableDeferred<Unit>()
        val result = async {
            resolve(
                listOf(req("a"), req("b")),
                lookupProduct = { if (it == "a") found(3) else found(1) },
                awaitRefresh = { refreshDone.await() }
            )
        }
        runCurrent()
        cities[3] = "Berlin"
        refreshDone.complete(Unit)
        runCurrent()
        assertEquals(listOf("Berlin", "Rome"), result.await().map { it.placement.city })
    }

    @Test
    fun noCityMissDoesNotAwaitTheRefresh() = runTest {
        var refreshCalls = 0
        resolve(listOf(req("a")), awaitRefresh = { refreshCalls++ })
        assertEquals(0, refreshCalls)
    }

    @Test
    fun rePlacementKeepsTheFirstPassLookups() = runTest {
        var lookups = 0
        resolve(listOf(req("a")), lookupProduct = {
            lookups++
            found(3)
        }, awaitRefresh = {
            cities[3] = "Berlin"
        })
        assertEquals(1, lookups)
    }

    @Test
    fun emptyRequestsGiveAnEmptyResult() = runTest {
        assertTrue(resolve(emptyList()).isEmpty())
    }
}
