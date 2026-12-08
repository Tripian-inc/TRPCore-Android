package com.tripian.trpcore.domain.usecase.timeline.sync

import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem
import com.tripian.trpcore.domain.model.itinerary.SegmentDestinationItem
import com.tripian.trpcore.repository.TimelineRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Items whose product lookup failed this open are neither added, re-timed, converted nor used to remove segments. */
class ProductLookupFailedItemsTest {

    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        previousCore = runCatching { TRPCore.core }.getOrNull()
        TRPCore.core = mockk<TRPCore>(relaxed = true) {
            every { getCurrentCurrency() } returns "USD"
        }
    }

    @After
    fun tearDown() {
        previousCore?.let { TRPCore.core = it }
    }

    private fun item(id: String, start: String, failed: Boolean, city: Int = 1, duration: Double? = 60.0) =
        SegmentActivityItem(
            title = "T$id",
            activityId = id,
            startDatetime = start,
            duration = duration,
            cityId = city,
            productLookupFailed = failed
        )

    private fun segment(type: String, id: String, city: Int, day: String, time: String = "10:00") =
        TimelineSegment().apply {
            segmentType = type
            cityId = city
            startDate = "$day $time"
            endDate = "$day $time"
            additionalData = TimelineSegmentAdditionalData().apply {
                activityId = id
                startDatetime = "$day $time"
                endDatetime = "$day $time"
            }
        }

    private fun timeline(segments: List<TimelineSegment>) =
        Timeline().apply { tripProfile = TimelineProfile().apply { this.segments = segments } }

    private fun itinerary(items: List<SegmentActivityItem>, cities: List<Int> = listOf(1)) =
        ItineraryWithActivities(
            startDatetime = "2026-12-01",
            endDatetime = "2026-12-10",
            uniqueId = "trip",
            destinationItems = cities.map { SegmentDestinationItem(title = "C", coordinate = "0,0", cityId = it) },
            tripItems = items
        )

    private val okItem get() = item("100", "2026-12-03 09:00", failed = false)
    private val badItem get() = item("200", "2026-12-04 09:00", failed = true)

    @Test
    fun hasUnresolvedProductLookupsReflectsTheFlag() {
        assertTrue(itinerary(listOf(okItem, badItem)).hasUnresolvedProductLookups)
        assertFalse(itinerary(listOf(okItem)).hasUnresolvedProductLookups)
    }

    @Test
    fun createSegmentsFromTripItemsOmitsTheFlaggedItem() {
        val titles = itinerary(listOf(okItem, badItem)).createSegmentsFromTripItems().map { it.title }
        assertTrue(titles.any { it == "T100" })
        assertFalse(titles.any { it == "T200" })
    }

    @Test
    fun addMissingSkipsTheFlaggedItemOnly() = runBlocking {
        val repo = mockk<TimelineRepository>(relaxed = true)
        AddMissingBookedActivitiesUseCase(repo)(
            AddMissingBookedActivitiesUseCase.Params("h", itinerary(listOf(okItem, badItem)), timeline(emptyList()))
        )
        coVerify(exactly = 1) { repo.editSegmentAsync("h", any()) }
        coVerify(exactly = 1) {
            repo.editSegmentAsync("h", match { it.additionalData?.activityId == "100" })
        }
    }

    @Test
    fun syncTimesRetimesTheOtherItemAndLeavesTheFlaggedOne() = runBlocking {
        val repo = mockk<TimelineRepository>(relaxed = true)
        val segments = listOf(
            segment(SegmentType.BOOKED_ACTIVITY, "100", 1, "2026-12-03", "08:00"),
            segment(SegmentType.BOOKED_ACTIVITY, "200", 1, "2026-12-04", "08:00")
        )
        val result = SyncBookedActivityTimesUseCase(repo)(
            SyncBookedActivityTimesUseCase.Params("h", itinerary(listOf(okItem, badItem)), timeline(segments))
        )
        assertTrue(result.mutated)
        coVerify(exactly = 1) { repo.editSegmentAsync("h", any()) }
        coVerify(exactly = 1) {
            repo.editSegmentAsync("h", match { it.additionalData?.activityId == "100" })
        }
    }

    @Test
    fun detectTransitionIgnoresTheFlaggedItem() = runBlocking {
        val segments = listOf(
            segment(SegmentType.RESERVED_ACTIVITY, "100", 1, "2026-12-03"),
            segment(SegmentType.RESERVED_ACTIVITY, "200", 1, "2026-12-04")
        )
        val transitions = DetectReservedToBookedTransitionUseCase()(
            DetectReservedToBookedTransitionUseCase.Params(timeline(segments), listOf(okItem, badItem))
        )
        assertEquals(listOf("100"), transitions.map { it.activityId })
    }

    @Test
    fun cityGuardSkipsCityRemovedButKeepsOtherReasons() {
        val inRemovedCity = segment(SegmentType.BOOKED_ACTIVITY, "100", 9, "2026-12-03")
        val outOfRange = segment(SegmentType.BOOKED_ACTIVITY, "300", 1, "2027-02-01")
        val stale = segment(SegmentType.BOOKED_ACTIVITY, "999", 1, "2026-12-03")

        val selection = ObsoleteSegmentSelector.select(
            listOf(inRemovedCity, outOfRange, stale),
            itinerary(listOf(okItem, badItem, item("300", "2027-02-01 09:00", failed = false)))
        )

        assertTrue(selection.cityGuardTripped)
        assertFalse(selection.reasons.containsValue(ObsoleteSegmentSelector.Reason.CITY_REMOVED))
        assertTrue(selection.reasons[0] != ObsoleteSegmentSelector.Reason.CITY_REMOVED)
        assertEquals(ObsoleteSegmentSelector.Reason.OUT_OF_DATE_RANGE, selection.reasons[1])
        assertEquals(ObsoleteSegmentSelector.Reason.NOT_IN_HOST_RESERVATIONS, selection.reasons[2])
    }

    @Test
    fun withoutFlaggedItemsCityRemovedStillSelects() {
        val inRemovedCity = segment(SegmentType.BOOKED_ACTIVITY, "100", 9, "2026-12-03")

        val selection = ObsoleteSegmentSelector.select(listOf(inRemovedCity), itinerary(listOf(okItem)))

        assertFalse(selection.cityGuardTripped)
        assertEquals(ObsoleteSegmentSelector.Reason.CITY_REMOVED, selection.reasons[0])
    }
}
