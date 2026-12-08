package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.base.SuspendUseCase
import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleChecker
import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.RouteLegCache
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.model.timeline.StepRouteInfo
import com.tripian.trpcore.domain.model.timeline.isMissingOrZero
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Add-time schedule check: reports the day's plans the candidate overlaps and, when it
 * overlaps none, the neighbours it cannot be reached from or cannot reach in time. A
 * candidate of a full day or longer is never checked. Travel times come from
 * [Params.legCache] or from [GetTimelineStepRoutesUseCase] within [ROUTE_TIMEOUT_MILLIS];
 * a failed, slow or unlocated route leg is skipped and a same-place neighbour is never
 * routed, so the check never throws for routing reasons.
 */
class CheckAddPlanScheduleUseCase @Inject constructor(
    private val getTimelineStepRoutesUseCase: GetTimelineStepRoutesUseCase
) : SuspendUseCase<AddPlanScheduleWarning, CheckAddPlanScheduleUseCase.Params>() {

    /**
     * @param coordinate location of the plan being added; null skips the travel check.
     * @param daySlots timed plans already on the candidate's day.
     * @param legCache travel minutes reused across checks; routed legs are stored in it, straight-line estimates are not.
     */
    data class Params(
        val candidate: ScheduleCandidate,
        val coordinate: Coordinate?,
        val daySlots: List<PlannedTimeSlot>,
        val legCache: RouteLegCache? = null
    )

    private data class RoutedNeighbour(val slot: PlannedTimeSlot, val location: Coordinate)

    private sealed interface Assessment {
        data class Settled(val warning: AddPlanScheduleWarning) : Assessment
        data class NeedsTravel(
            val origin: Coordinate,
            val previous: RoutedNeighbour?,
            val next: RoutedNeighbour?
        ) : Assessment
    }

    /**
     * The check's result when no route request is needed: full-day, overlapping, unlocated
     * or neighbour-less candidates, or travel legs all found in [Params.legCache]. Null
     * when a route leg still has to be fetched.
     */
    fun resolveWithoutRoutes(params: Params): AddPlanScheduleWarning? {
        val travel = when (val assessment = assess(params)) {
            is Assessment.Settled -> return assessment.warning
            is Assessment.NeedsTravel -> assessment
        }
        val cache = params.legCache ?: return null
        val previousMinutes = travel.previous?.let { cache.minutes(it.location, travel.origin) ?: return null }
        val nextMinutes = travel.next?.let { cache.minutes(travel.origin, it.location) ?: return null }
        return travelWarning(params.candidate, travel, previousMinutes, nextMinutes)
    }

    override suspend fun execute(params: Params): AddPlanScheduleWarning {
        val travel = when (val assessment = assess(params)) {
            is Assessment.Settled -> return assessment.warning
            is Assessment.NeedsTravel -> assessment
        }
        val cache = params.legCache
        var previousMinutes = travel.previous?.let { cache?.minutes(it.location, travel.origin) }
        var nextMinutes = travel.next?.let { cache?.minutes(travel.origin, it.location) }
        val missingPrevious = travel.previous?.takeIf { previousMinutes == null }
        val missingNext = travel.next?.takeIf { nextMinutes == null }

        if (missingPrevious != null || missingNext != null) {
            val waypoints = listOfNotNull(
                missingPrevious?.let { GetTimelineStepRoutesUseCase.Waypoint(it.location, PREVIOUS_WAYPOINT_ID) },
                GetTimelineStepRoutesUseCase.Waypoint(travel.origin, CANDIDATE_WAYPOINT_ID),
                missingNext?.let { GetTimelineStepRoutesUseCase.Waypoint(it.location, NEXT_WAYPOINT_ID) }
            )
            val routes = fetchRoutes(waypoints).orEmpty()
            missingPrevious?.let { neighbour ->
                val route = routes.routeTo(CANDIDATE_WAYPOINT_ID)
                previousMinutes = route?.durationMinutesRoundedUp
                route?.takeUnless { it.isEstimated }
                    ?.let { cache?.put(neighbour.location, travel.origin, it.durationMinutesRoundedUp) }
            }
            missingNext?.let { neighbour ->
                val route = routes.routeTo(NEXT_WAYPOINT_ID)
                nextMinutes = route?.durationMinutesRoundedUp
                route?.takeUnless { it.isEstimated }
                    ?.let { cache?.put(travel.origin, neighbour.location, it.durationMinutesRoundedUp) }
            }
        }
        return travelWarning(params.candidate, travel, previousMinutes, nextMinutes)
    }

    private fun assess(params: Params): Assessment {
        if (AddPlanScheduleChecker.spansFullDay(params.candidate)) {
            return Assessment.Settled(AddPlanScheduleWarning())
        }
        val conflicts = AddPlanScheduleChecker.conflicts(params.candidate, params.daySlots)
        if (conflicts.isNotEmpty()) return Assessment.Settled(AddPlanScheduleWarning(conflicts = conflicts))

        val origin = params.coordinate?.takeUnless { it.isMissingOrZero() }
            ?: return Assessment.Settled(AddPlanScheduleWarning())
        val neighbours = AddPlanScheduleChecker.neighbours(params.candidate, params.daySlots)
        val previous = neighbours.previous?.routedFrom(origin)
        val next = neighbours.next?.routedFrom(origin)
        if (previous == null && next == null) return Assessment.Settled(AddPlanScheduleWarning())
        return Assessment.NeedsTravel(origin, previous, next)
    }

    private fun travelWarning(
        candidate: ScheduleCandidate,
        travel: Assessment.NeedsTravel,
        previousMinutes: Int?,
        nextMinutes: Int?
    ): AddPlanScheduleWarning = AddPlanScheduleWarning(
        fromPrevious = travel.previous?.let { neighbour ->
            previousMinutes?.let { AddPlanScheduleChecker.shortfallFromPrevious(candidate, neighbour.slot, it) }
        },
        toNext = travel.next?.let { neighbour ->
            nextMinutes?.let { AddPlanScheduleChecker.shortfallToNext(candidate, neighbour.slot, it) }
        }
    )

    /**
     * The neighbour with its coordinate when a route to [origin] is worth asking for; null
     * when it has no location or sits at the same place, where travel counts as zero.
     */
    private fun PlannedTimeSlot.routedFrom(origin: Coordinate): RoutedNeighbour? {
        val location = coordinate?.takeUnless { it.isMissingOrZero() } ?: return null
        if (AddPlanScheduleChecker.isSamePlace(location, origin)) return null
        return RoutedNeighbour(this, location)
    }

    private fun List<StepRouteInfo>.routeTo(waypointId: Int): StepRouteInfo? =
        firstOrNull { it.toStepId == waypointId }

    private suspend fun fetchRoutes(waypoints: List<GetTimelineStepRoutesUseCase.Waypoint>): List<StepRouteInfo>? {
        val routes = runCatching {
            withTimeoutOrNull(ROUTE_TIMEOUT_MILLIS) {
                getTimelineStepRoutesUseCase(GetTimelineStepRoutesUseCase.Params(waypoints))
            }
        }.getOrNull()
        currentCoroutineContext().ensureActive()
        return routes
    }

    companion object {
        const val ROUTE_TIMEOUT_MILLIS = 4_000L
        private const val PREVIOUS_WAYPOINT_ID = -1
        private const val CANDIDATE_WAYPOINT_ID = 0
        private const val NEXT_WAYPOINT_ID = 1
    }
}
