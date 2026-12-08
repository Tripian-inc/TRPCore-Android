package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.one.api.timeline.model.TimelineSegmentSettings
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.model.itinerary.ItineraryCoordinate
import com.tripian.trpcore.domain.model.itinerary.SegmentFavoriteItem
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TourRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar

/** Pins that an activity of unknown duration is sent with end = start, and a known one with start + duration. */
class ReservedActivityEndTimeTest {

    private lateinit var repository: TimelineRepository
    private lateinit var sent: io.mockk.CapturingSlot<TimelineSegmentSettings>
    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true) {
            every { getCurrentCurrency() } returns "USD"
        }
        repository = mockk(relaxed = true)
        sent = slot()
        coEvery { repository.editSegmentAsync(any(), capture(sent)) } returns Unit
    }

    @After
    fun tearDown() {
        previousCore?.let { TRPCore.core = it }
    }

    private fun tour(duration: Double?) = TourProduct().apply {
        productId = "p1"
        providerId = 7
        this.duration = duration
    }

    private fun createFromTour(duration: Double?, slot: String = "10:00") = runBlocking {
        CreateReservedActivitySegmentUseCase(repository, mockk<TourRepository>(relaxed = true))(
            CreateReservedActivitySegmentUseCase.Params(
                tripHash = "hash",
                tour = tour(duration),
                selectedDate = "2026-12-01",
                selectedTimeSlot = slot,
                cityId = 1,
                isTourResolved = true
            )
        )
    }

    private fun favorite(duration: Double?) = SegmentFavoriteItem(
        activityId = "a1",
        title = "Fav",
        cityName = "City",
        cityId = 1,
        coordinate = ItineraryCoordinate(lat = 1.0, lng = 2.0),
        duration = duration
    )

    private fun createFromFavorite(duration: Double?, endTime: String? = null, start: String = "10:00") = runBlocking {
        val date = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 1, 0, 0, 0) }.time
        CreateReservedActivityFromFavoriteUseCase(repository)(
            CreateReservedActivityFromFavoriteUseCase.Params(
                tripHash = "hash",
                favorite = favorite(duration),
                selectedDate = date,
                startTime = start,
                endTime = endTime
            )
        )
    }

    @Test
    fun tourWithNullDurationIsSentAsAPoint() {
        createFromTour(null)
        assertEquals("2026-12-01 10:00", sent.captured.startDate)
        assertEquals("2026-12-01 10:00", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun tourWithZeroDurationIsSentAsAPoint() {
        createFromTour(0.0)
        assertEquals("2026-12-01 10:00", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun tourWithNegativeDurationIsSentAsAPoint() {
        createFromTour(-5.0)
        assertEquals("2026-12-01 10:00", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun tourWithKnownDurationEndsAfterThatDuration() {
        createFromTour(90.0)
        assertEquals("2026-12-01 11:30", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun favoriteWithNullDurationIsSentAsAPoint() {
        createFromFavorite(null)
        assertEquals("2026-12-01 10:00", sent.captured.startDate)
        assertEquals("2026-12-01 10:00", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun favoriteWithZeroDurationIsSentAsAPoint() {
        createFromFavorite(0.0)
        assertEquals("2026-12-01 10:00", sent.captured.endDate)
        assertNotNull(sent.captured.additionalData?.endDatetime)
    }

    @Test
    fun favoriteWithKnownDurationEndsAfterThatDuration() {
        createFromFavorite(90.0)
        assertEquals("2026-12-01 11:30", sent.captured.endDate)
    }

    @Test
    fun favoriteExplicitEndTimeWinsOverUnknownDuration() {
        createFromFavorite(null, endTime = "12:15")
        assertEquals("2026-12-01 12:15", sent.captured.endDate)
    }

    @Test
    fun tourCrossingMidnightIsClampedToTheSameDate() {
        createFromTour(180.0, slot = "22:00")
        assertEquals("2026-12-01 22:00", sent.captured.startDate)
        assertEquals("2026-12-01 23:59", sent.captured.endDate)
        assertEquals("2026-12-01", sent.captured.additionalData?.endDatetime?.substring(0, 10))
    }

    @Test
    fun favoriteCrossingMidnightIsClampedToTheSameDate() {
        createFromFavorite(120.0, start = "23:00")
        assertEquals("2026-12-01 23:00", sent.captured.startDate)
        assertEquals("2026-12-01 23:59", sent.captured.endDate)
        assertEquals("2026-12-01", sent.captured.additionalData?.endDatetime?.substring(0, 10))
    }
}
