package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.one.api.timeline.model.TimelineSegmentSettings
import com.tripian.one.api.tour.model.TourLocation
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.one.api.tour.model.TourProductLookupResponse
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TourRepository
import com.tripian.trpcore.repository.base.ResponseModelBase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class CreateReservedActivitySegmentUseCaseLookupTest {

    private lateinit var timelineRepository: TimelineRepository
    private lateinit var tourRepository: TourRepository
    private lateinit var useCase: CreateReservedActivitySegmentUseCase
    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true) {
            io.mockk.every { getCurrentCurrency() } returns "USD"
        }
        timelineRepository = mockk(relaxed = true)
        tourRepository = mockk(relaxed = true)
        useCase = CreateReservedActivitySegmentUseCase(timelineRepository, tourRepository)
    }

    @After
    fun tearDown() {
        previousCore?.let { TRPCore.core = it }
    }

    private fun tour(productId: String = "p1", lat: Double? = null, lon: Double? = null) = TourProduct().apply {
        this.productId = productId
        providerId = 7
        if (lat != null || lon != null) {
            locations = listOf(TourLocation().apply {
                this.lat = lat
                this.lon = lon
            })
        }
    }

    private fun lookupReturns(data: TourProduct?) {
        coEvery { tourRepository.lookupTourProductAsync(any(), any()) } returns mockk<TourProductLookupResponse> {
            io.mockk.every { this@mockk.data } returns data
        }
    }

    private fun params(tour: TourProduct, resolved: Boolean = false) =
        CreateReservedActivitySegmentUseCase.Params(
            tripHash = "hash",
            tour = tour,
            selectedDate = "2026-12-01",
            selectedTimeSlot = "10:00",
            cityId = 1,
            isTourResolved = resolved
        )

    @Test fun zeroZeroCoordinateIsNotUsable() =
        assertNull(CreateReservedActivitySegmentUseCase.usableCoordinate(tour(lat = 0.0, lon = 0.0)))

    @Test fun missingLatitudeIsNotUsable() =
        assertNull(CreateReservedActivitySegmentUseCase.usableCoordinate(tour(lat = null, lon = 2.0)))

    @Test fun missingLongitudeIsNotUsable() =
        assertNull(CreateReservedActivitySegmentUseCase.usableCoordinate(tour(lat = 1.0, lon = null)))

    @Test fun noLocationsIsNotUsable() =
        assertNull(CreateReservedActivitySegmentUseCase.usableCoordinate(tour()))

    @Test fun realCoordinateIsUsable() {
        val c = CreateReservedActivitySegmentUseCase.usableCoordinate(tour(lat = 41.38, lon = 2.17))
        assertNotNull(c)
        assertEquals(41.38, c!!.lat, 0.0)
        assertEquals(2.17, c.lng, 0.0)
    }

    @Test fun oneZeroComponentIsStillUsable() =
        assertNotNull(CreateReservedActivitySegmentUseCase.usableCoordinate(tour(lat = 0.0, lon = 2.0)))

    @Test fun tourWithCoordinateIsReturnedWithoutLookup() = runBlocking {
        val t = tour(lat = 41.0, lon = 2.0)
        assertSame(t, useCase.lookupResolvedTour(t))
        coVerify(exactly = 0) { tourRepository.lookupTourProductAsync(any(), any()) }
    }

    @Test fun emptyProductIdReturnsNullWithoutLookup() = runBlocking {
        assertNull(useCase.lookupResolvedTour(tour(productId = "")))
        coVerify(exactly = 0) { tourRepository.lookupTourProductAsync(any(), any()) }
    }

    @Test fun successfulLookupReturnsDataOnce() = runBlocking {
        val resolved = tour(lat = 1.0, lon = 1.0)
        lookupReturns(resolved)
        assertSame(resolved, useCase.lookupResolvedTour(tour()))
        coVerify(exactly = 1) { tourRepository.lookupTourProductAsync(7, "p1") }
    }

    @Test fun throwingLookupReturnsNull() = runBlocking {
        coEvery { tourRepository.lookupTourProductAsync(any(), any()) } throws RuntimeException("boom")
        assertNull(useCase.lookupResolvedTour(tour()))
    }

    @Test fun nullLookupDataReturnsNull() = runBlocking {
        lookupReturns(null)
        assertNull(useCase.lookupResolvedTour(tour()))
    }

    @Test fun resolvedParamsSkipLookupOnExecute() = runBlocking {
        useCase(params(tour(), resolved = true))
        coVerify(exactly = 0) { tourRepository.lookupTourProductAsync(any(), any()) }
        coVerify(exactly = 1) { timelineRepository.editSegmentAsync("hash", any<TimelineSegmentSettings>()) }
    }

    @Test fun unresolvedParamsWithoutCoordinateLookUpOnceOnExecute() = runBlocking {
        lookupReturns(null)
        useCase(params(tour(), resolved = false))
        coVerify(exactly = 1) { tourRepository.lookupTourProductAsync(7, "p1") }
        coVerify(exactly = 1) { timelineRepository.editSegmentAsync("hash", any<TimelineSegmentSettings>()) }
    }
}
