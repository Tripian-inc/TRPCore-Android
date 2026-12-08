package com.tripian.trpcore.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.R
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.base.awaitCallback
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.Preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val CITY_LIST_LIMIT = 1000
private const val CITY_LIST_FRESHNESS_MS = 10 * 60 * 1000L

class TripRepository @Inject constructor(
    val service: ServiceWrapper,
    val preferences: Preferences
) {

    @Volatile
    private var items: List<City> = emptyList()

    @Volatile
    private var itemsLanguage: String? = null

    @Volatile
    private var cityListSession = 0

    @Volatile
    private var emptyCityResponse: Pair<String, Int>? = null
    private val gson = Gson()
    private val cacheLoadLock = Mutex()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cityListRefresh = SharedRefresh(
        scope = refreshScope,
        freshnessMs = CITY_LIST_FRESHNESS_MS,
        clock = { System.nanoTime() / 1_000_000 },
        refresh = ::fetchCitiesFromApi
    )

    private class CachedCityList(val cities: List<City>, val language: String?)

    private fun saveCitiesToCache(cities: List<City>, language: String) {
        if (cities.isNotEmpty()) {
            val json = gson.toJson(cities)
            preferences.setString(Preferences.Keys.CACHED_CITIES, json)
            preferences.setString(Preferences.Keys.CACHED_CITIES_LANGUAGE, language)
        }
    }

    private fun loadCitiesFromCache(): CachedCityList {
        val json = preferences.getString(Preferences.Keys.CACHED_CITIES, "")
        if (json.isNullOrEmpty()) return CachedCityList(emptyList(), null)
        val cities: List<City> = try {
            val type = object : TypeToken<List<City>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val language = preferences.getString(Preferences.Keys.CACHED_CITIES_LANGUAGE, "")
            .takeIf { it.isNotEmpty() }
        return CachedCityList(cities, language)
    }

    /** Loads the persisted city list into memory off the main thread when memory is empty. */
    private suspend fun loadCacheIntoMemoryIfEmpty() {
        if (items.isNotEmpty()) return
        cacheLoadLock.withLock {
            if (items.isNotEmpty()) return
            val cached = withContext(Dispatchers.IO) { loadCitiesFromCache() }
            if (cached.cities.isNotEmpty() && items.isEmpty()) {
                items = cached.cities
                itemsLanguage = cached.language
                CityTimeZones.register(cached.cities)
            }
        }
    }

    /**
     * Replaces the city list with the one from the API.
     *
     * @return true only when a non-empty list arrived; an empty or missing list keeps the current one.
     */
    private suspend fun fetchCitiesFromApi(language: String): Boolean {
        val session = cityListSession
        return try {
            val cities = service.getCitiesAsync(null, CITY_LIST_LIMIT, null).data
                ?.takeIf { it.isNotEmpty() }
            if (cities != null) {
                val sortedCities = cities.sortedBy { it.name }
                items = sortedCities
                itemsLanguage = language
                saveCitiesToCache(sortedCities, language)
                emptyCityResponse = null
            } else {
                emptyCityResponse = language to session
            }
            CityTimeZones.register(items)
            cities != null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            CityTimeZones.register(items)
            false
        }
    }

    /**
     * Makes the city list available and keeps it fresh. Safe to call repeatedly and concurrently.
     *
     * The persisted list is loaded into memory off the main thread. When it was fetched in the
     * current request language it is used right away and refreshed in the background; otherwise
     * the call waits for the refresh. Concurrent callers share one in-flight request, and a list
     * refreshed within the freshness window is not requested again. After an empty or missing
     * list the call is not repeated until the next [startNewCityListSession].
     *
     * City timezones are registered by id so time/day pickers can resolve the city clock even
     * when the selected city object carries no timezone. The list is published as an immutable
     * snapshot so readers on other threads never observe a partially replaced list.
     *
     * @return true when a city list is available.
     */
    suspend fun prefetchCitiesAsync(): Boolean {
        loadCacheIntoMemoryIfEmpty()
        val language = service.tone.getLanguage()
        if (emptyCityResponse == language to cityListSession) return items.isNotEmpty()
        val refresh = cityListRefresh.request(language)
        if (items.isNotEmpty() && itemsLanguage == language) return true
        return refresh.await() || items.isNotEmpty()
    }

    /**
     * Requests the city list from the API even when it is fresh (joining a request already in
     * flight) and waits for it. Falls back to the cached list on failure.
     *
     * @return true when a city list is available.
     */
    suspend fun refreshCitiesAsync(): Boolean {
        loadCacheIntoMemoryIfEmpty()
        val refreshed = cityListRefresh.request(service.tone.getLanguage(), force = true).await()
        return refreshed || items.isNotEmpty()
    }

    /**
     * Waits for the city-list request in flight for the current request language, if any.
     *
     * @return true when such a request was running and succeeded.
     */
    suspend fun awaitPendingCityRefresh(): Boolean =
        cityListRefresh.pending(service.tone.getLanguage())?.await() ?: false

    /** Starts a new SDK opening: the next [prefetchCitiesAsync] requests the list once more. */
    fun startNewCityListSession() {
        cityListSession++
        cityListRefresh.invalidate()
    }

    fun getCachedCityById(cityId: Int): City? = items.find { it.id == cityId }

    fun getCachedCities(): List<City> = items.toList()

    fun hasCachedCities(): Boolean = items.isNotEmpty()

    /**
     * Find a city by name from the cache.
     * @param cityName City name to search (case-insensitive)
     * @param countryName Optional country name for more precise matching
     */
    fun findCityByName(cityName: String, countryName: String? = null): City? {
        val normalizedCityName = cityName.trim().lowercase()
        return items.find { city ->
            val cityNameMatches = city.name?.trim()?.lowercase() == normalizedCityName
            if (countryName != null && cityNameMatches) {
                val normalizedCountryName = countryName.trim().lowercase()
                city.country?.name?.trim()?.lowercase() == normalizedCountryName
            } else {
                cityNameMatches
            }
        }
    }

    /**
     * Find a city by coordinate from the cache.
     * Uses distance calculation to find the nearest city within threshold.
     */
    fun findCityByCoordinate(lat: Double, lng: Double, thresholdKm: Double = 50.0): City? {
        return items.filter { city ->
            city.coordinate?.let { coord ->
                val distance = calculateDistance(lat, lng, coord.lat, coord.lng)
                distance <= thresholdKm
            } ?: false
        }.minByOrNull { city ->
            city.coordinate?.let { coord ->
                calculateDistance(lat, lng, coord.lat, coord.lng)
            } ?: Double.MAX_VALUE
        }
    }

    /** Haversine formula — distance in kilometers. */
    private fun calculateDistance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadius = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLng / 2) * Math.sin(dLng / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return earthRadius * c
    }

    /**
     * Resolve cities by coordinates using API; used when the city is not
     * found in cache. Throws on network error.
     */
    suspend fun resolveCitiesByCoordinatesAsync(
        coordinates: List<Coordinate>
    ): CityResolveResult = awaitCallback { ok, fail ->
        TRPCore.core.trpRest.resolveCitiesByCoordinates(
            coordinates = coordinates,
            success = { response ->
                val resolvedCities = mutableListOf<City>()
                val unresolvedCityNames = mutableListOf<String>()

                response.data?.forEach { resolveData ->
                    if (resolveData.cityId == null || resolveData.cityId == 0) {
                        resolveData.cityName?.let { unresolvedCityNames.add(it) }
                    } else {
                        getCachedCityById(resolveData.cityId!!)?.let {
                            resolvedCities.add(it)
                        }
                    }
                }

                val result = when {
                    resolvedCities.isEmpty() ->
                        CityResolveResult.AllFailed(unresolvedCityNames)
                    unresolvedCityNames.isNotEmpty() ->
                        CityResolveResult.PartialSuccess(resolvedCities, unresolvedCityNames)
                    else ->
                        CityResolveResult.Success(resolvedCities)
                }
                ok(result)
            },
            error = { error ->
                fail(error ?: Exception("City resolve failed"))
            }
        )
    }

    fun clearItems() {
        items = emptyList()
        itemsLanguage = null
    }

    fun getContinentImage(slug: String): Int {
        return when (slug) {
            "europe" -> R.drawable.trp_im_europa
            "north-america" -> R.drawable.trp_im_north_america
            "south-america" -> R.drawable.trp_im_south_america
            "africa" -> R.drawable.trp_im_africa
            "asia" -> R.drawable.trp_im_asia
            "australia", "oceania" -> R.drawable.trp_im_australia
            else -> R.drawable.trp_im_europa
        }
    }
}
