package com.tripian.trpcore.ui.timeline.mapper

import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Map bottom cards of booked activities with an unassigned (placeholder) time. */
class MapItemMapperBookedTimeTest {

    private val mapper = MapItemMapper()

    private fun segment(type: String, start: String, end: String, duration: Double, id: String) =
        TimelineSegment().apply {
            segmentType = type
            startDate = "2024-05-01 $start"
            endDate = "2024-05-01 $end"
            additionalData = TimelineSegmentAdditionalData().apply {
                activityId = id
                title = "Title $id"
                this.duration = duration
                startDatetime = "2024-05-01T$start:00"
                endDatetime = "2024-05-01T$end:00"
            }
        }

    private fun pendingBooked(id: String) =
        TimelineDisplayItem.BookedActivity(
            segment(SegmentType.BOOKED_ACTIVITY, "00:00", "23:59", -1.0, id), isReserved = false, segmentIndex = 0
        )

    private fun timedBooked(id: String) =
        TimelineDisplayItem.BookedActivity(
            segment(SegmentType.BOOKED_ACTIVITY, "09:00", "10:00", 60.0, id), isReserved = false, segmentIndex = 1
        )

    private fun flexibleReserved(id: String) =
        TimelineDisplayItem.FlexibleActivity(
            segment(SegmentType.RESERVED_ACTIVITY, "00:00", "23:59", -1.0, id), segmentIndex = 2
        )

    @Test
    fun pendingBookedItemHasNoTimeAndIsMarkedPending() {
        val item = mapper.buildMapBottomItems(listOf(pendingBooked("p")), emptySet()).single()
        assertNull(item.time)
        assertTrue(item.isTimePending)
        assertEquals("booked", item.type)
        assertFalse(item.isFlexible)
        assertEquals(1, item.order)
    }

    @Test
    fun pendingBookedItemKeepsNormalNumbering() {
        val items = mapper.buildMapBottomItems(
            listOf(timedBooked("a"), pendingBooked("p"), timedBooked("b")), emptySet()
        )
        assertEquals(listOf(1, 2, 3), items.map { it.order })
    }

    @Test
    fun timedBookedItemKeepsFormattedTime() {
        val item = mapper.buildMapBottomItems(listOf(timedBooked("a")), emptySet()).single()
        assertEquals("09:00", item.time)
        assertFalse(item.isTimePending)
        assertEquals("booked", item.type)
    }

    @Test
    fun reservedFlexibleItemIsUnchanged() {
        val item = mapper.buildMapBottomItems(listOf(flexibleReserved("f")), emptySet()).single()
        assertEquals("flexible", item.type)
        assertTrue(item.isFlexible)
        assertFalse(item.isTimePending)
        assertNull(item.time)
        assertEquals(0, item.order)
    }
}
