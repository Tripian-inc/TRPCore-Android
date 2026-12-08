package com.tripian.trpcore.domain.model.timeline

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.util.TimeSpanRule
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The time interval a new plan is about to occupy. [end] is the real end, which may fall
 * on the next calendar day for a slot that runs past midnight.
 */
data class ScheduleCandidate(
    val start: Date,
    val end: Date
)

/** The plans that sit right before and right after a candidate on its day. */
data class ScheduleNeighbours(
    val previous: PlannedTimeSlot?,
    val next: PlannedTimeSlot?
)

/**
 * A neighbour that cannot be reached in time.
 *
 * @param travelMinutes route time between the two plans, rounded up.
 * @param gapMinutes free minutes between the two plans.
 */
data class TravelShortfall(
    val slot: PlannedTimeSlot,
    val travelMinutes: Int,
    val gapMinutes: Long
)

/** Everything the add-time check found for one candidate. */
data class AddPlanScheduleWarning(
    val conflicts: List<PlannedTimeSlot> = emptyList(),
    val fromPrevious: TravelShortfall? = null,
    val toNext: TravelShortfall? = null
) {
    val hasIssue: Boolean
        get() = conflicts.isNotEmpty() || fromPrevious != null || toNext != null
}

/**
 * Pure rules of the add-time schedule check: full-day exemption, overlap, neighbour
 * selection, same-place detection and travel feasibility. Overlap is [TimeSpanRule.overlaps],
 * the rule the timeline's "Time overlap" label uses: touching intervals never conflict and an
 * item of unknown duration counts as a point.
 */
object AddPlanScheduleChecker {

    const val FULL_DAY_MILLIS = 24L * 60 * 60 * 1000
    const val SAME_PLACE_METERS = 50.0
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** True for a candidate of 24 hours or longer; like the timeline, such a plan is never checked. */
    fun spansFullDay(candidate: ScheduleCandidate): Boolean =
        candidate.end.time - candidate.start.time >= FULL_DAY_MILLIS

    /** Great-circle distance between two coordinates, in meters. */
    fun distanceMeters(from: Coordinate, to: Coordinate): Double {
        val deltaLat = Math.toRadians(to.lat - from.lat)
        val deltaLng = Math.toRadians(to.lng - from.lng)
        val a = sin(deltaLat / 2) * sin(deltaLat / 2) +
            cos(Math.toRadians(from.lat)) * cos(Math.toRadians(to.lat)) * sin(deltaLng / 2) * sin(deltaLng / 2)
        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** True when two plans are under [SAME_PLACE_METERS] apart, so travel between them counts as zero. */
    fun isSamePlace(from: Coordinate, to: Coordinate): Boolean = distanceMeters(from, to) < SAME_PLACE_METERS

    /** Day slots that overlap [candidate] under [TimeSpanRule.overlaps], in their original order. */
    fun conflicts(candidate: ScheduleCandidate, daySlots: List<PlannedTimeSlot>): List<PlannedTimeSlot> =
        daySlots.filter { slot ->
            TimeSpanRule.overlaps(candidate.start, candidate.end, slot.start, slot.end)
        }

    /**
     * Previous = latest-ending slot that ends at or before the candidate start; next =
     * earliest-starting slot that starts at or after the candidate end. Slots whose end
     * is before their start carry no usable interval and are never picked; a point slot
     * (end = start) is eligible.
     */
    fun neighbours(candidate: ScheduleCandidate, daySlots: List<PlannedTimeSlot>): ScheduleNeighbours {
        val ordered = daySlots.filter { !it.end.before(it.start) }
        val previous = ordered
            .filter { !it.end.after(candidate.start) }
            .maxByOrNull { it.end.time }
        val next = ordered
            .filter { !it.start.before(candidate.end) }
            .minByOrNull { it.start.time }
        return ScheduleNeighbours(previous, next)
    }

    /** Whole minutes from [from] to [to]; never negative. */
    fun gapMinutes(from: Date, to: Date): Long =
        TimeUnit.MILLISECONDS.toMinutes(to.time - from.time).coerceAtLeast(0L)

    /** True when the route needs more minutes than the gap leaves; equality is reachable. */
    fun isUnreachable(travelMinutes: Int, gapMinutes: Long): Boolean = travelMinutes > gapMinutes

    /** Shortfall for the previous → candidate leg, or null when it is reachable. */
    fun shortfallFromPrevious(
        candidate: ScheduleCandidate,
        previous: PlannedTimeSlot,
        travelMinutes: Int
    ): TravelShortfall? {
        val gap = gapMinutes(previous.end, candidate.start)
        return if (isUnreachable(travelMinutes, gap)) TravelShortfall(previous, travelMinutes, gap) else null
    }

    /** Shortfall for the candidate → next leg, or null when it is reachable. */
    fun shortfallToNext(
        candidate: ScheduleCandidate,
        next: PlannedTimeSlot,
        travelMinutes: Int
    ): TravelShortfall? {
        val gap = gapMinutes(candidate.end, next.start)
        return if (isUnreachable(travelMinutes, gap)) TravelShortfall(next, travelMinutes, gap) else null
    }
}
