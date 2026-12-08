package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date

/** An unknown-duration reserved activity is a point in conflict detection. */
class ReservedActivityConflictSpanTest {

    private val builder = TimelineDisplayItemBuilder(mockk<TripRepository>(relaxed = true))
    private val day: Date = Calendar.getInstance().apply { set(2026, Calendar.JUNE, 15, 0, 0, 0) }.time

    private fun reserved(start: String, end: String?, duration: Double?) = TimelineSegment().apply {
        segmentType = SegmentType.RESERVED_ACTIVITY
        startDate = "2026-06-15 $start"
        endDate = end?.let { "2026-06-15 $it" }
        additionalData = TimelineSegmentAdditionalData().apply {
            startDatetime = "2026-06-15 $start"
            endDatetime = end?.let { "2026-06-15 $it" }
            this.duration = duration
        }
    }

    private fun booked(start: String, end: String) = TimelineSegment().apply {
        segmentType = SegmentType.BOOKED_ACTIVITY
        startDate = "2026-06-15 $start"
        endDate = "2026-06-15 $end"
    }

    private fun timeline(vararg segments: TimelineSegment) = Timeline().apply {
        tripProfile = TimelineProfile().apply { this.segments = segments.toList() }
    }

    private fun conflicts(vararg segments: TimelineSegment): List<Boolean> =
        builder.conflictStampedItems(timeline(*segments), day, emptyList())
            .filterIsInstance<TimelineDisplayItem.BookedActivity>()
            .map { it.hasConflict }

    private fun slotSpanMillis(vararg segments: TimelineSegment): Long {
        val slots = builder.plannedTimeSlots(timeline(*segments), day, emptyList())
        assertEquals(1, slots.size)
        return slots[0].end.time - slots[0].start.time
    }

    @Test
    fun nullEndReservedActivityIsAPointAndDoesNotConflictWithALaterBooking() {
        assertEquals(listOf(false, false), conflicts(reserved("10:00", null, null), booked("11:30", "12:30")))
    }

    @Test
    fun nullEndReservedActivityConflictsWithABookingCoveringItsStart() {
        assertEquals(listOf(true, true), conflicts(reserved("10:00", null, null), booked("09:30", "10:30")))
    }

    @Test
    fun endEqualToStartReservedActivityIsAPoint() {
        assertEquals(listOf(false, false), conflicts(reserved("10:00", "10:00", null), booked("11:30", "12:30")))
    }

    @Test
    fun pointReservedActivityAtBookingEndDoesNotConflict() {
        assertEquals(listOf(false, false), conflicts(reserved("11:00", null, null), booked("10:00", "11:00")))
    }

    @Test
    fun pointReservedActivityAtBookingStartConflicts() {
        assertEquals(listOf(true, true), conflicts(reserved("10:00", "10:00", null), booked("10:00", "11:00")))
    }

    @Test
    fun twoPointsInTheSameMinuteConflict() {
        assertEquals(listOf(true, true), conflicts(reserved("10:00", null, null), reserved("10:00", "10:00", null)))
    }

    @Test
    fun twoPointsInDifferentMinutesDoNotConflict() {
        assertEquals(listOf(false, false), conflicts(reserved("10:00", null, null), reserved("10:01", null, null)))
    }

    @Test
    fun knownDurationLimitsTheConflictSpan() {
        assertEquals(listOf(false, false), conflicts(reserved("10:00", "10:45", 45.0), booked("11:00", "12:00")))
    }

    @Test
    fun knownEndStillConflictsInsideItsSpan() {
        assertEquals(listOf(true, true), conflicts(reserved("10:00", "10:45", 45.0), booked("10:30", "11:30")))
    }

    @Test
    fun plannedTimeSlotOfNullEndIsAPoint() {
        assertEquals(0L, slotSpanMillis(reserved("10:00", null, null)))
    }

    @Test
    fun plannedTimeSlotOfEqualEndIsAPoint() {
        assertEquals(0L, slotSpanMillis(reserved("10:00", "10:00", null)))
    }

    @Test
    fun explicitEndReservedActivityKeepsItsOwnEnd() {
        assertEquals(60 * 60_000L, slotSpanMillis(reserved("10:00", "11:00", null)))
        assertTrue(conflicts(reserved("10:00", "11:00", null), booked("11:00", "12:00")).none { it })
    }
}
