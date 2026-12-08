package com.tripian.trpcore.repository

import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.cities.model.GetCitiesResponse
import com.tripian.trpcore.util.Preferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pins how [TripRepository] serves the cached city list and shares the network refresh. */
class TripRepositoryCityRefreshTest {

    private val service: ServiceWrapper = mockk(relaxed = true)
    private val preferences = Preferences(FakeContext())
    private val networkGate = CompletableDeferred<Unit>()
    private val requestStarted = CompletableDeferred<Unit>()

    private fun city(cityId: Int, cityName: String) =
        Gson().fromJson("{\"id\":$cityId,\"name\":\"$cityName\"}", City::class.java)

    private fun response(vararg cities: City) = mockk<GetCitiesResponse> {
        every { data } returns cities.toList()
    }

    private fun cache(language: String?, vararg cities: City) {
        preferences.setString(Preferences.Keys.CACHED_CITIES, Gson().toJson(cities.toList()))
        language?.let { preferences.setString(Preferences.Keys.CACHED_CITIES_LANGUAGE, it) }
    }

    private fun nullDataResponse() = mockk<GetCitiesResponse> {
        every { data } returns null
    }

    private fun persistedCities() = preferences.getString(Preferences.Keys.CACHED_CITIES, "")

    @Before
    fun setUp() {
        every { service.tone.getLanguage() } returns "en"
    }

    @Test
    fun cacheInCurrentLanguageIsServedWithoutWaitingForTheNetwork(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } coAnswers {
            requestStarted.complete(Unit)
            networkGate.await()
            response(city(2, "Paris"))
        }
        val repository = TripRepository(service, preferences)

        val available = withTimeout(5_000) { repository.prefetchCitiesAsync() }

        assertTrue(available)
        assertEquals(listOf(1), repository.getCachedCities().map { it.id })
        networkGate.complete(Unit)
    }

    @Test
    fun emptyCacheWaitsForTheNetworkResult(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } coAnswers {
            requestStarted.complete(Unit)
            networkGate.await()
            response(city(2, "Paris"))
        }
        val repository = TripRepository(service, preferences)

        val pending = async { repository.prefetchCitiesAsync() }
        withTimeout(5_000) { requestStarted.await() }
        assertFalse(pending.isCompleted)
        networkGate.complete(Unit)

        assertTrue(withTimeout(5_000) { pending.await() })
        assertEquals(listOf(2), repository.getCachedCities().map { it.id })
    }

    @Test
    fun cacheInAnotherLanguageWaitsForTheNetwork(): Unit = runBlocking {
        cache("tr", city(1, "Roma"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } coAnswers {
            requestStarted.complete(Unit)
            networkGate.await()
            response(city(1, "Rome"))
        }
        val repository = TripRepository(service, preferences)

        val pending = async { repository.prefetchCitiesAsync() }
        withTimeout(5_000) { requestStarted.await() }
        assertFalse(pending.isCompleted)
        networkGate.complete(Unit)

        assertTrue(withTimeout(5_000) { pending.await() })
        assertEquals("Rome", repository.getCachedCities().single().name)
    }

    @Test
    fun concurrentPrefetchesIssueASingleNetworkRequest(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } coAnswers {
            requestStarted.complete(Unit)
            networkGate.await()
            response(city(2, "Paris"))
        }
        val repository = TripRepository(service, preferences)

        val calls = List(3) { async { repository.prefetchCitiesAsync() } }
        withTimeout(5_000) { requestStarted.await() }
        networkGate.complete(Unit)

        assertTrue(withTimeout(5_000) { calls.all { it.await() } })
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun awaitPendingCityRefreshIsFalseWhenNothingRuns(): Unit = runBlocking {
        val repository = TripRepository(service, preferences)

        assertFalse(repository.awaitPendingCityRefresh())
        coVerify(exactly = 0) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun awaitPendingCityRefreshJoinsTheRunningRefresh(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } coAnswers {
            requestStarted.complete(Unit)
            networkGate.await()
            response(city(2, "Paris"))
        }
        val repository = TripRepository(service, preferences)
        repository.prefetchCitiesAsync()

        val waiting = async { repository.awaitPendingCityRefresh() }
        withTimeout(5_000) { requestStarted.await() }
        networkGate.complete(Unit)

        assertTrue(withTimeout(5_000) { waiting.await() })
        assertEquals(listOf(2), repository.getCachedCities().map { it.id })
    }

    @Test
    fun newSessionRequestsTheListAgain(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns response(city(2, "Paris"))
        val repository = TripRepository(service, preferences)

        repository.prefetchCitiesAsync()
        repository.prefetchCitiesAsync()
        repository.startNewCityListSession()
        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()

        coVerify(exactly = 2) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun emptyResponseIsNotRequestedAgainInTheSameOpening(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        val persistedBefore = persistedCities()
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns response()
        val repository = TripRepository(service, preferences)

        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()
        assertTrue(repository.prefetchCitiesAsync())
        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()

        assertEquals(listOf(1), repository.getCachedCities().map { it.id })
        assertEquals(persistedBefore, persistedCities())
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun emptyResponseWithoutCacheReportsNoListAndIsNotRepeatedInTheSameOpening(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns response()
        val repository = TripRepository(service, preferences)

        assertFalse(repository.prefetchCitiesAsync())
        assertFalse(repository.prefetchCitiesAsync())
        assertFalse(repository.prefetchCitiesAsync())

        assertTrue(repository.getCachedCities().isEmpty())
        assertEquals("", persistedCities())
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun nullDataResponseIsNotRequestedAgainInTheSameOpening(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        val persistedBefore = persistedCities()
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns nullDataResponse()
        val repository = TripRepository(service, preferences)

        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()
        assertTrue(repository.prefetchCitiesAsync())
        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()

        assertEquals(listOf(1), repository.getCachedCities().map { it.id })
        assertEquals(persistedBefore, persistedCities())
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun nullDataResponseWithoutCacheReportsNoListAndIsNotRepeatedInTheSameOpening(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns nullDataResponse()
        val repository = TripRepository(service, preferences)

        assertFalse(repository.prefetchCitiesAsync())
        assertFalse(repository.prefetchCitiesAsync())

        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun newOpeningAfterAnEmptyResponseRequestsExactlyOnce(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns response()
        val repository = TripRepository(service, preferences)

        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()
        repository.prefetchCitiesAsync()
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }

        repository.startNewCityListSession()
        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()
        assertTrue(repository.prefetchCitiesAsync())
        repository.awaitPendingCityRefresh()

        coVerify(exactly = 2) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun nonEmptyResponseOnTheNewOpeningClearsTheEmptyGuard(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } returnsMany
            listOf(response(), response(city(2, "Paris")), response(city(3, "Oslo")))
        val repository = TripRepository(service, preferences)

        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()

        repository.startNewCityListSession()
        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()
        assertEquals(listOf(2), repository.getCachedCities().map { it.id })
        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()
        coVerify(exactly = 2) { service.getCitiesAsync(any(), any(), any()) }

        repository.startNewCityListSession()
        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()

        assertEquals(listOf(3), repository.getCachedCities().map { it.id })
        coVerify(exactly = 3) { service.getCitiesAsync(any(), any(), any()) }
    }

    @Test
    fun forcedRefreshStillRequestsWhenTheEmptyGuardIsSet(): Unit = runBlocking {
        cache("en", city(1, "Rome"))
        coEvery { service.getCitiesAsync(any(), any(), any()) } returnsMany
            listOf(response(), response(city(2, "Paris")))
        val repository = TripRepository(service, preferences)

        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()
        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }

        assertTrue(repository.refreshCitiesAsync())

        coVerify(exactly = 2) { service.getCitiesAsync(any(), any(), any()) }
        assertEquals(listOf(2), repository.getCachedCities().map { it.id })
    }

    @Test
    fun nonEmptyResponseMarksTheListFresh(): Unit = runBlocking {
        coEvery { service.getCitiesAsync(any(), any(), any()) } returns response(city(2, "Paris"))
        val repository = TripRepository(service, preferences)

        repository.prefetchCitiesAsync()
        repository.prefetchCitiesAsync()
        repository.awaitPendingCityRefresh()

        coVerify(exactly = 1) { service.getCitiesAsync(any(), any(), any()) }
    }
}
