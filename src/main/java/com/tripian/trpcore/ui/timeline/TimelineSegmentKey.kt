package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.TimelineSegment

/**
 * Index-free identity of a timeline segment, captured when the user taps it so the segment
 * can be found again after the list has been re-fetched and re-indexed.
 *
 * A segment with an activity id or booking id is identified by its type and those ids; its
 * day ids only break ties. A segment with neither is identified by its type and day ids.
 * Start, end, city and title break the remaining ties.
 */
data class TimelineSegmentKey(
    val segmentType: String?,
    val dayIds: List<Int>?,
    val activityId: String?,
    val bookingId: String?,
    val startDate: String?,
    val endDate: String?,
    val cityId: Int?,
    val title: String?
) {

    private val hasBookingIdentity: Boolean
        get() = !activityId.isNullOrEmpty() || !bookingId.isNullOrEmpty()

    private val hasStrongIdentity: Boolean
        get() = hasBookingIdentity || !dayIds.isNullOrEmpty()

    private fun sharesIdentityWith(segment: TimelineSegment): Boolean =
        segment.segmentType == segmentType &&
            segment.additionalData?.activityId == activityId &&
            segment.additionalData?.bookingId == bookingId &&
            (hasBookingIdentity || sharesDayIdsWith(segment))

    private fun sharesDayIdsWith(segment: TimelineSegment): Boolean =
        segment.dayIds.orEmpty() == dayIds.orEmpty()

    private fun matchesTiebreak(segment: TimelineSegment): Boolean =
        sharesDayIdsWith(segment) &&
            segment.startDate == startDate &&
            segment.endDate == endDate &&
            segment.cityId == cityId &&
            segment.title == title

    /**
     * Index of the segment this key points at in [segments], or null when it is gone or
     * cannot be told apart from another segment.
     */
    fun locateIn(segments: List<TimelineSegment>?): Int? {
        val candidates = segments.orEmpty().withIndex().filter { sharesIdentityWith(it.value) }
        if (candidates.size == 1 && hasStrongIdentity) return candidates.single().index
        return candidates.singleOrNull { matchesTiebreak(it.value) }?.index
    }

    companion object {
        fun of(segment: TimelineSegment): TimelineSegmentKey = TimelineSegmentKey(
            segmentType = segment.segmentType,
            dayIds = segment.dayIds?.toList(),
            activityId = segment.additionalData?.activityId,
            bookingId = segment.additionalData?.bookingId,
            startDate = segment.startDate,
            endDate = segment.endDate,
            cityId = segment.cityId,
            title = segment.title
        )
    }
}
