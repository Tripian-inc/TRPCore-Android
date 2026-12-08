package com.tripian.trpcore.domain.usecase.timeline.sync

import com.tripian.one.api.timeline.model.Timeline
import com.tripian.trpcore.base.SuspendUseCase
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem
import com.tripian.trpcore.domain.model.timeline.TransitionInfo
import javax.inject.Inject

/**
 * DetectReservedToBookedTransitionUseCase
 *
 * Finds reserved_activity segments whose product now arrives as booked in
 * tripItems. Pairing comes from [BookedActivityPairing]: a reserved segment only
 * takes an item no booked segment already holds, one item per segment, same day
 * first. An item whose product lookup failed this open keeps its reserved segment
 * until a later open. Pure detection — no API calls.
 * iOS Reference: Guide Operation 3 (Reserved → Booked Transition)
 */
class DetectReservedToBookedTransitionUseCase @Inject constructor() :
    SuspendUseCase<List<TransitionInfo>, DetectReservedToBookedTransitionUseCase.Params>() {

    data class Params(
        val timeline: Timeline,
        val tripItems: List<SegmentActivityItem>
    )

    override suspend fun execute(params: Params): List<TransitionInfo> {
        val segments = params.timeline.tripProfile?.segments ?: return emptyList()
        return BookedActivityPairing.plan(params.tripItems, segments).reserved.pairs
            .filterNot { it.item.productLookupFailed }
            .mapNotNull { match ->
                val activityId = segments[match.segmentIndex].additionalData?.activityId
                    ?: return@mapNotNull null
                TransitionInfo(
                    segmentIndex = match.segmentIndex,
                    activityId = activityId,
                    tripItem = match.item
                )
            }
    }
}
