package com.tripian.trpcore.ui.splash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the splash's per-reservation product lookups, and the zone lookups that depend on them,
 * concurrently, and places each reservation with [ReservationCityResolver].
 *
 * Results keep the request order. Each zone id is looked up at most once. When a placement
 * misses a city in the local list, the placements are computed once more against the list
 * left by the opening's city-list refresh, so the result does not depend on whether that
 * refresh finished before or after the lookups. Cancellation thrown by a lookup propagates.
 */
internal object ReservationLookups {

    data class Request(val productId: String?, val zoneId: String?)

    data class Outcome<C : Any>(
        val lookup: ProductLookupOutcome,
        val placement: ReservationCityResolver.Resolution<C>
    )

    /**
     * @param lookupProduct looks a non-blank product id up.
     * @param lookupZone looks a zone id's city up.
     * @param cityListLoaded whether a local city list is available, read at each placement.
     * @param findCity looks a city id up in the local city list.
     * @param awaitCityListRefresh waits for the opening's city-list refresh while it is still running.
     */
    suspend fun <C : Any> resolveAll(
        requests: List<Request>,
        lookupProduct: suspend (String) -> ProductLookupOutcome,
        lookupZone: suspend (String) -> ZoneCityLookup,
        cityListLoaded: () -> Boolean,
        findCity: (Int) -> C?,
        awaitCityListRefresh: suspend () -> Unit
    ): List<Outcome<C>> = coroutineScope {
        val zones = ZoneLookupMemo(this, lookupZone)
        val missedCity = AtomicBoolean(false)
        val trackingFindCity: (Int) -> C? = { id ->
            findCity(id).also { if (it == null) missedCity.set(true) }
        }

        suspend fun place(request: Request, lookup: ProductLookupOutcome, find: (Int) -> C?) =
            ReservationCityResolver.resolve(
                productCityId = lookup.product?.cityId,
                cityListLoaded = cityListLoaded(),
                findCity = find,
                zoneCity = { request.zoneId?.let { zones.get(it) } ?: ZoneCityLookup.NoMatch }
            )

        val firstPass = requests.map { request ->
            async {
                val lookup = request.productId?.takeIf { it.isNotBlank() }
                    ?.let { lookupProduct(it) }
                    ?: ProductLookupOutcome.NOT_LOOKED_UP
                Outcome(lookup, place(request, lookup, trackingFindCity))
            }
        }.awaitAll()

        if (!missedCity.get()) return@coroutineScope firstPass

        awaitCityListRefresh()
        requests.zip(firstPass) { request, outcome ->
            async { Outcome(outcome.lookup, place(request, outcome.lookup, findCity)) }
        }.awaitAll()
    }

    private class ZoneLookupMemo(
        private val scope: CoroutineScope,
        private val lookup: suspend (String) -> ZoneCityLookup
    ) {
        private val lock = Mutex()
        private val lookups = HashMap<String, Deferred<ZoneCityLookup>>()

        suspend fun get(zoneId: String): ZoneCityLookup =
            lock.withLock { lookups.getOrPut(zoneId) { scope.async { lookup(zoneId) } } }.await()
    }
}
