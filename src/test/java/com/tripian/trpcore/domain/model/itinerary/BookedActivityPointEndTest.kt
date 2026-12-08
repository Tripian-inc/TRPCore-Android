package com.tripian.trpcore.domain.model.itinerary

import com.tripian.trpcore.base.TRPCore
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A booked/reserved item with a start and no computable end is built as a point (end = start). */
class BookedActivityPointEndTest {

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
        endDatetime = "2026-12-03 23:59",
        uniqueId = "u1"
    )

    private fun build(start: String?, end: String?, duration: Double?) =
        itinerary.createBookedActivitySegment(
            SegmentActivityItem(title = "T", startDatetime = start, endDatetime = end, duration = duration)
        )

    @Test
    fun unknownDurationEndsAtStart() {
        val segment = build("2026-12-01 08:00", null, null)
        assertEquals("2026-12-01 08:00", segment.endDate)
        assertEquals("2026-12-01 08:00", segment.additionalData?.endDatetime)
    }

    @Test
    fun zeroDurationEndsAtStart() {
        val segment = build("2026-12-01 08:00", null, 0.0)
        assertEquals("2026-12-01 08:00", segment.endDate)
    }

    @Test
    fun knownDurationStillComputesEnd() {
        val segment = build("2026-12-01 08:00", null, 90.0)
        assertEquals("2026-12-01 09:30", segment.endDate)
        assertEquals("2026-12-01 09:30", segment.additionalData?.endDatetime)
    }

    @Test
    fun givenEndIsKept() {
        val segment = build("2026-12-01 08:00", "2026-12-01 10:00", null)
        assertEquals("2026-12-01 10:00", segment.endDate)
    }

    @Test
    fun itemWithoutStartBorrowsTripRange() {
        val segment = build(null, null, null)
        assertEquals("2026-12-03 23:59", segment.endDate)
    }
}
