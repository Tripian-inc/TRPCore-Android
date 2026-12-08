package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.one.api.timeline.model.TimelineSegmentSettings
import com.tripian.one.api.tour.model.TourLocation
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.trpcore.base.SuspendUseCase
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TourRepository
import com.tripian.trpcore.repository.base.ResponseModelBase
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.TimeSpanRule
import com.tripian.trpcore.util.extensions.resolveFlexibleWindow
import com.tripian.trpcore.util.extensions.toAdditionalDataIso
import javax.inject.Inject

/**
 * CreateReservedActivitySegmentUseCase
 * Creates a reserved_activity segment for a tour/activity.
 *
 * When the tour carries no usable coordinate, it is resolved through
 * `tour-api/product-lookup` first so the segment has either a real coordinate
 * or an explicit `isNoLocation = true` flag.
 */
class CreateReservedActivitySegmentUseCase @Inject constructor(
    private val timelineRepository: TimelineRepository,
    private val tourRepository: TourRepository
) : SuspendUseCase<ResponseModelBase, CreateReservedActivitySegmentUseCase.Params>() {

    data class Params(
        val tripHash: String,
        val tour: TourProduct,
        val selectedDate: String,      // Format: "yyyy-MM-dd"
        val selectedTimeSlot: String,  // Format: "HH:mm". Ignored when [isFlexible].
        val adults: Int = 1,
        val cityId: Int,
        val slotPrice: Double? = null, // Minimum price from selected time slot (if available)
        /**
         * Flexible (any-time) activity flag. When true, the segment is created
         * with 00:00–23:59 placeholders and duration = -1, rendered as FlexibleActivity.
         */
        val isFlexible: Boolean = false,
        /**
         * Activity ids [selectedDate] already holds, so the engine does not suggest
         * them again for that day.
         */
        val excludedActivityIds: List<String> = emptyList(),
        /**
         * True when [tour] already comes from [lookupResolvedTour], so the product
         * lookup is not repeated.
         */
        val isTourResolved: Boolean = false
    )

    companion object {
        const val SEGMENT_TYPE_RESERVED_ACTIVITY = "reserved_activity"

        /** The tour's first location as a coordinate; a missing or (0, 0) lat/lon means none. */
        fun usableCoordinate(tour: TourProduct): Coordinate? =
            tour.locations?.firstOrNull()?.toCoordinateOrNull()

        private fun TourLocation.toCoordinateOrNull(): Coordinate? {
            val latitude = lat ?: return null
            val longitude = lon ?: return null
            if (latitude == 0.0 && longitude == 0.0) return null
            return Coordinate().apply {
                this.lat = latitude
                this.lng = longitude
            }
        }
    }

    override suspend fun execute(params: Params): ResponseModelBase {
        val resolvedTour = if (params.isTourResolved) params.tour else resolveTour(params.tour)
        val segment = buildSegment(params, resolvedTour)
        timelineRepository.editSegmentAsync(params.tripHash, segment)
        return ResponseModelBase().apply { status = 200 }
    }

    /**
     * Returns the tour to use when building the segment. If the search-result
     * tour already carries a valid coordinate we trust it; otherwise we fetch
     * the canonical product record (which typically includes coordinate and
     * city). Lookup failures fall back to the original tour — the add still
     * proceeds, the resulting segment is just flagged `isNoLocation`.
     */
    private suspend fun resolveTour(tour: TourProduct): TourProduct =
        lookupResolvedTour(tour) ?: tour

    /**
     * [tour] itself when it has a usable coordinate, otherwise its product-lookup
     * record. Null when there is no product id, the lookup fails or it returns no
     * product; a non-null result can be passed back with [Params.isTourResolved].
     */
    suspend fun lookupResolvedTour(tour: TourProduct): TourProduct? {
        if (usableCoordinate(tour) != null) return tour
        val productId = tour.productId
        if (productId.isEmpty()) return null
        return try {
            tourRepository.lookupTourProductAsync(
                providerId = tour.providerId,
                productId = productId
            ).data
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * additionalData datetimes are ISO-8601 while segment-level startDate/endDate
     * stay "yyyy-MM-dd HH:mm" — the two formats are intentional (iOS spec).
     * For flexible activities [resolveFlexibleWindow] keeps today's request ahead
     * of "now", since the backend rejects segments starting in the past.
     * A timed activity of unknown duration is sent with end = start.
     */
    private fun buildSegment(p: Params, tour: TourProduct): TimelineSegmentSettings {
        val startDatetime: String
        val endDatetime: String
        val effectiveDuration: Double?
        if (p.isFlexible) {
            val cityId = if (p.cityId > 0) p.cityId else tour.cityId
            val (start, end) = resolveFlexibleWindow(p.selectedDate, CityTimeZones.timezoneFor(cityId))
            startDatetime = "${p.selectedDate} $start"
            endDatetime = "${p.selectedDate} $end"
            effectiveDuration = -1.0
        } else {
            startDatetime = "${p.selectedDate} ${p.selectedTimeSlot}"
            endDatetime = TimeSpanRule.endOrStart(
                startDatetime,
                calculateEndTime(p.selectedDate, p.selectedTimeSlot, tour.duration)
            )
            effectiveDuration = tour.duration
        }

        val coordinate = usableCoordinate(tour)
        val noLocation = coordinate == null

        val additionalData = TimelineSegmentAdditionalData().apply {
            activityId = tour.productId
            title = tour.title
            imageUrl = tour.images?.firstOrNull()?.url
            this.startDatetime = startDatetime.toAdditionalDataIso()
            this.endDatetime = endDatetime.toAdditionalDataIso()
            this.coordinate = coordinate
            this.isNoLocation = noLocation
            duration = effectiveDuration
            price = p.slotPrice ?: tour.price
            currency = tour.currency ?: "EUR"
            rating = tour.rating
            reviewCount = tour.ratingCount
        }

        val resolvedCityId = if (p.cityId > 0) p.cityId else tour.cityId

        return TimelineSegmentSettings().apply {
            title = tour.title
            cityId = resolvedCityId
            startDate = startDatetime
            endDate = endDatetime
            adults = p.adults
            segmentType = SEGMENT_TYPE_RESERVED_ACTIVITY
            this.additionalData = additionalData
            available = false
            distinctPlan = true
            excludedActivityIds = p.excludedActivityIds.takeIf { it.isNotEmpty() }
            currency = TRPCore.core.getCurrentCurrency()
        }
    }

    /**
     * "yyyy-MM-dd HH:mm" end on [date] for an activity starting at [startTime] with [duration]
     * minutes, clamped to 23:59 by [ReservedActivityDuration.endTime]; null when the duration is unknown.
     */
    private fun calculateEndTime(date: String, startTime: String, duration: Double?): String? =
        ReservedActivityDuration.endTime(startTime, duration)?.let { "$date $it" }
}
