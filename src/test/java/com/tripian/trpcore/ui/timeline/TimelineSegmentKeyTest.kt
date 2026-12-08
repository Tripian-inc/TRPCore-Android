package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pins how [TimelineSegmentKey] re-finds a segment after the list was re-fetched. */
class TimelineSegmentKeyTest {

    private fun segment(
        type: String = "itinerary",
        days: List<Int>? = null,
        activity: String? = null,
        booking: String? = null,
        start: String? = "2026-01-01 10:00",
        end: String? = "2026-01-01 12:00",
        city: Int? = 1,
        name: String? = "A"
    ) = TimelineSegment().apply {
        segmentType = type
        dayIds = days
        startDate = start
        endDate = end
        cityId = city
        title = name
        if (activity != null || booking != null) {
            additionalData = TimelineSegmentAdditionalData().apply {
                activityId = activity
                bookingId = booking
            }
        }
    }

    @Test
    fun `test segment is found after the list is reordered and prepended`() {
        val target = segment(days = listOf(2), activity = "act-1")
        val key = TimelineSegmentKey.of(target)
        val refreshed = listOf(
            segment(days = listOf(9), activity = "new"),
            segment(days = listOf(3), activity = "other"),
            segment(days = listOf(2), activity = "act-1")
        )

        assertEquals(2, key.locateIn(refreshed))
    }

    @Test
    fun `test removed segment yields null`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(2), activity = "act-1"))

        assertNull(key.locateIn(listOf(segment(days = listOf(3), activity = "other"))))
        assertNull(key.locateIn(null))
        assertNull(key.locateIn(emptyList()))
    }

    @Test
    fun `test ambiguous identity is resolved by the tiebreak fields`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(1), start = "s2", end = "e2", name = "B"))
        val list = listOf(
            segment(days = listOf(1), start = "s1", end = "e1", name = "A"),
            segment(days = listOf(1), start = "s2", end = "e2", name = "B")
        )

        assertEquals(1, key.locateIn(list))
    }

    @Test
    fun `test ambiguous identity without a unique tiebreak yields null`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(1)))
        val list = listOf(segment(days = listOf(1)), segment(days = listOf(1)))

        assertNull(key.locateIn(list))
    }

    @Test
    fun `test weak identity requires the tiebreak to match`() {
        val key = TimelineSegmentKey.of(segment(start = "s1", name = "A"))

        assertNull(key.locateIn(listOf(segment(start = "s2", name = "A"))))
        assertEquals(0, key.locateIn(listOf(segment(start = "s1", name = "A"))))
    }

    @Test
    fun `test single strong identity match wins even when the times changed`() {
        val key = TimelineSegmentKey.of(segment(booking = "b-1", start = "old"))

        assertEquals(0, key.locateIn(listOf(segment(booking = "b-1", start = "new"))))
    }

    @Test
    fun `test segment with an activity id is found after its day ids changed`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(2), activity = "act-1"))

        assertEquals(0, key.locateIn(listOf(segment(days = listOf(5), activity = "act-1"))))
    }

    @Test
    fun `test two segments sharing an activity id that the tiebreak cannot split yield null`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(2), activity = "act-1"))
        val list = listOf(
            segment(days = listOf(5), activity = "act-1"),
            segment(days = listOf(6), activity = "act-1")
        )

        assertNull(key.locateIn(list))
    }

    @Test
    fun `test two segments sharing an activity id are split by the tiebreak`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(2), activity = "act-1"))
        val list = listOf(
            segment(days = listOf(5), activity = "act-1"),
            segment(days = listOf(2), activity = "act-1")
        )

        assertEquals(1, key.locateIn(list))
    }

    @Test
    fun `test segment without ids still requires matching day ids`() {
        val key = TimelineSegmentKey.of(segment(days = listOf(2)))

        assertNull(key.locateIn(listOf(segment(days = listOf(3)))))
        assertEquals(0, key.locateIn(listOf(segment(days = listOf(2)))))
    }
}
