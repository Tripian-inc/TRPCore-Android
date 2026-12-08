package com.tripian.trpcore.domain.model.itinerary

import com.tripian.trpcore.base.TRPCore
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A booked item whose duration crosses midnight is clamped to 23:59 of its start day. */
class BookedActivityClampTest {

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

    private val itinerary = ItineraryWithActivities(
        startDatetime = "2026-12-01 00:00",
        endDatetime = "2026-12-10 23:59",
        uniqueId = "u1"
    )

    private fun build(start: String?, end: String?, duration: Double?) =
        itinerary.createBookedActivitySegment(
            SegmentActivityItem(title = "T", startDatetime = start, endDatetime = end, duration = duration)
        )

    @Test
    fun durationCrossingMidnightEndsAt2359AndSendsCoveredMinutes() {
        val segment = build("2026-12-03 22:30", null, 180.0)
        assertEquals("2026-12-03 23:59", segment.endDate)
        assertEquals("2026-12-03 23:59", segment.additionalData?.endDatetime)
        assertEquals(89.0, segment.additionalData?.duration)
    }

    @Test
    fun durationInsideTheDayIsKeptUnchanged() {
        val segment = build("2026-12-03 10:00", null, 300.0)
        assertEquals("2026-12-03 15:00", segment.endDate)
        assertEquals(300.0, segment.additionalData?.duration)
    }

    @Test
    fun missingDurationEndsAtStart() {
        val segment = build("2026-12-03 22:30", null, null)
        assertEquals("2026-12-03 22:30", segment.endDate)
    }

    @Test
    fun explicitHostEndIsKeptWithTheItemDuration() {
        val segment = build("2026-12-03 22:30", "2026-12-04 01:30", 180.0)
        assertEquals("2026-12-04 01:30", segment.endDate)
        assertEquals("2026-12-04 01:30", segment.additionalData?.endDatetime)
        assertEquals(180.0, segment.additionalData?.duration)
    }
}
