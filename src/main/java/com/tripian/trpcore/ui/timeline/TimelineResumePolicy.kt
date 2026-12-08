package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.Timeline
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities

/**
 * Decides whether an open with reservations resumes the stored timeline or replaces it with a
 * new one: the stored timeline is replaced only when its own day range does not overlap the
 * itinerary's (inclusive). Days are compared as calendar dates, independent of the device time
 * zone. Pure: no I/O, no Android dependencies.
 */
internal object TimelineResumePolicy {

    private const val SENTINEL_TITLE = "TimelineDate"
    private const val DAY_LENGTH = 10
    private val DAY_PATTERN = Regex("""(\d{4})-(\d{2})-(\d{2})""")

    enum class Decision { RESUME, RECREATE }

    /** Inclusive range of "yyyy-MM-dd" days; fixed-width days order lexicographically. */
    data class DayRange(val start: String, val end: String) {
        override fun toString(): String = "$start..$end"
    }

    /** [Decision.RESUME] when either range is unknown. */
    fun decide(existing: DayRange?, incoming: DayRange?): Decision = when {
        existing == null || incoming == null -> Decision.RESUME
        overlaps(existing, incoming) -> Decision.RESUME
        else -> Decision.RECREATE
    }

    fun overlaps(lhs: DayRange, rhs: DayRange): Boolean = lhs.start <= rhs.end && rhs.start <= lhs.end

    /**
     * The TimelineDate sentinel's range when its days parse, otherwise the earliest start and
     * latest end day over all trip profile segments; null when no segment day parses.
     */
    fun timelineDayRange(timeline: Timeline): DayRange? {
        val segments = timeline.tripProfile?.segments.orEmpty()
        segments.firstOrNull { it.title == SENTINEL_TITLE && !it.available }
            ?.let { sentinel -> dayRange(sentinel.startDate, sentinel.endDate) }
            ?.let { return it }
        val start = segments.mapNotNull { day(it.startDate) }.minOrNull() ?: return null
        val end = segments.mapNotNull { day(it.endDate) }.maxOrNull() ?: return null
        return DayRange(start, end)
    }

    fun itineraryDayRange(itinerary: ItineraryWithActivities): DayRange? =
        dayRange(itinerary.startDatetime, itinerary.endDatetime)

    fun dayRange(start: String?, end: String?): DayRange? {
        val startDay = day(start) ?: return null
        val endDay = day(end) ?: return null
        return DayRange(startDay, endDay)
    }

    /**
     * The leading "yyyy-MM-dd" of a "yyyy-MM-dd", "yyyy-MM-dd HH:mm" or ISO
     * "yyyy-MM-dd'T'HH:mm:ss" value; null when it is missing or not a real calendar date.
     */
    fun day(value: String?): String? {
        val trimmed = value?.trim() ?: return null
        if (trimmed.length < DAY_LENGTH) return null
        val candidate = trimmed.substring(0, DAY_LENGTH)
        val match = DAY_PATTERN.matchEntire(candidate) ?: return null
        val (year, month, dayOfMonth) = match.destructured.toList().map { it.toInt() }
        if (month !in 1..12 || dayOfMonth !in 1..daysInMonth(year, month)) return null
        return candidate
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}
