package com.tripian.trpcore.domain.model.itinerary

import android.os.Parcelable
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.one.api.timeline.model.TimelineSegmentSettings
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.usecase.timeline.ReservedActivityDuration
import com.tripian.trpcore.util.TimeSpanRule
import kotlinx.parcelize.Parcelize

/**
 * Main Itinerary model - Used to start the SDK
 *
 * This model transfers the user's travel information to the SDK.
 * SDK uses this information to create a Timeline or fetch an existing one.
 */
@Parcelize
data class ItineraryWithActivities(
    val tripName: String? = null,
    val startDatetime: String,                             // Format: "yyyy-MM-dd HH:mm"
    val endDatetime: String,                               // Format: "yyyy-MM-dd HH:mm"
    val uniqueId: String,
    val tripianHash: String? = null,                       // Existing timeline hash if available
    val destinationItems: List<SegmentDestinationItem> = emptyList(),    // Optional - Can fallback to tripItems
    val favouriteItems: List<SegmentFavoriteItem>? = null,
    val tripItems: List<SegmentActivityItem>? = null       // Booked/Reserved activities
) : Parcelable {

    /**
     * True when a trip item's product or zone-city lookup failed transiently this open, so
     * [destinationItems] may be missing that item's real city.
     */
    val hasUnresolvedProductLookups: Boolean
        get() = tripItems.orEmpty().any { it.productLookupFailed }

    /**
     * Always returns null — cityId from the itinerary model is not used;
     * the city is resolved from coordinates instead.
     */
    fun getFirstCityId(): Int? = null

    /**
     * Returns the coordinate of the first destination.
     * Falls back to tripItems if destinationItems is empty.
     */
    fun getFirstCoordinate(): ItineraryCoordinate? =
        destinationItems.firstOrNull()?.getCoordinateObject()
            ?: tripItems?.firstOrNull()?.coordinate

    /**
     * Gets adult count from tripItems (from first item or default 1)
     */
    fun getAdultCount(): Int = tripItems?.firstOrNull()?.adultCount ?: 1

    /**
     * Gets child count from tripItems (from first item or default 0)
     */
    fun getChildCount(): Int = tripItems?.firstOrNull()?.childCount ?: 0

    /**
     * Checks if itinerary has any location data (from destinationItems or tripItems)
     */
    fun hasLocationData(): Boolean =
        destinationItems.isNotEmpty() || !tripItems.isNullOrEmpty()

    /**
     * Returns the city name from first destination or tripItem.
     * Used for city search when cityId is not available.
     */
    fun getFirstCityName(): String? =
        destinationItems.firstOrNull()?.title
            ?: tripItems?.firstOrNull()?.cityName

    /**
     * Returns the country name from first destination or tripItem.
     * Used for more accurate city search.
     */
    fun getFirstCountryName(): String? =
        destinationItems.firstOrNull()?.countryName
            ?: tripItems?.firstOrNull()?.countryName

    /**
     * Converts tripItems to TimelineSegmentSettings list and inserts a single
     * TimelineDate control segment carrying the trip's date range at index 0
     * (iOS contract: keeps server-side index stability across re-fetches). Items whose
     * product lookup failed are left for the add-missing sweep of a later open.
     *
     * @param defaultCityId Fallback cityId for TimelineDate when destinationItems has none
     */
    fun createSegmentsFromTripItems(defaultCityId: Int? = null): List<TimelineSegmentSettings> {
        val segments = tripItems?.filterNot { it.productLookupFailed }?.map { item ->
            createBookedActivitySegment(item)
        }?.toMutableList() ?: mutableListOf()

        buildTimelineDateSegment(defaultCityId)?.let { segments.add(0, it) }

        return segments
    }

    /**
     * Builds the TimelineDate control segment matching the iOS payload:
     * "yyyy-MM-dd 00:00" / "yyyy-MM-dd 23:59", available=false,
     * distinctPlan=true.
     *
     * Accepts host date strings in any of: "yyyy-MM-dd HH:mm", "yyyy-MM-dd",
     * or "yyyy-MM-dd'T'HH:mm:ss" — we only need the date prefix.
     */
    internal fun buildTimelineDateSegment(defaultCityId: Int? = null): TimelineSegmentSettings? {
        val startDatePart = extractDatePart(startDatetime) ?: return null
        val endDatePart = extractDatePart(endDatetime) ?: return null

        return TimelineSegmentSettings().apply {
            this.title = "TimelineDate"
            this.startDate = "$startDatePart 00:00"
            this.endDate = "$endDatePart 23:59"
            this.segmentType = "itinerary"
            this.cityId = destinationItems.firstOrNull()?.cityId ?: defaultCityId
            this.adults = getAdultCount()
            this.children = getChildCount()
            this.available = false
            this.distinctPlan = true
            this.currency = TRPCore.core.getCurrentCurrency()
        }
    }

    /**
     * Pulls the "yyyy-MM-dd" prefix off a host-supplied datetime. Mirrors iOS
     * `extractDateString` but is tolerant of the ISO `T` separator so hosts
     * that send `"2026-06-15T09:00:00"` still get a usable TimelineDate.
     */
    private fun extractDatePart(datetime: String): String? {
        if (datetime.isEmpty()) return null
        val candidate = datetime.take(10)
        return candidate.takeIf { it.length == 10 && it[4] == '-' && it[7] == '-' }
    }

    /**
     * Creates a booked activity segment from SegmentActivityItem.
     * Single source of truth — initial create, the add-missing sweep and the
     * reserved→booked sync all build the payload here, so a booked cell never
     * renders with half its `additionalData` missing.
     * cityId is only sent once the SDK resolved it itself (product-lookup, then
     * coordinate); an unresolved item omits it and leaves the server to infer one
     * from the coordinate. Items without datetimes borrow the trip-level range; a timed
     * item of unknown duration is sent with end = start. A derived end never passes 23:59
     * of the start day; when clamped, the duration sent is the minutes actually covered.
     */
    internal fun createBookedActivitySegment(item: SegmentActivityItem): TimelineSegmentSettings {
        val span = bookedSpan(item)
        val resolvedEndDatetime = item.startDatetime?.takeIf { it.isNotBlank() }
            ?.let { TimeSpanRule.endOrStart(it, span.end) }
            ?: span.end

        return TimelineSegmentSettings().apply {
            title = item.title
            startDate = item.startDatetime ?: this@ItineraryWithActivities.startDatetime
            endDate = resolvedEndDatetime ?: this@ItineraryWithActivities.endDatetime
            segmentType = "booked_activity"
            available = false
            distinctPlan = true
            TRPCore.host.anchorBookedActivityCityId(this, item)
            adults = item.adultCount
            children = item.childCount
            cityId = item.cityId?.takeIf { it > 0 }
            currency = TRPCore.core.getCurrentCurrency()

            // Coordinate — only when present. A missing coordinate flags the
            // segment as "no exact location" (additionalData.isNoLocation) instead
            // of dropping a marker at a placeholder / city centre.
            val coord = item.coordinate?.let {
                com.tripian.one.api.pois.model.Coordinate().apply {
                    lat = it.lat
                    lng = it.lng
                }
            }
            coordinate = coord

            additionalData = TimelineSegmentAdditionalData().apply {
                activityId = item.activityId
                bookingId = item.bookingId
                this.title = item.title
                imageUrl = item.imageUrl
                startDatetime = item.startDatetime
                endDatetime = resolvedEndDatetime
                cancellation = item.cancellation
                duration = span.duration
                item.price?.let { price ->
                    this.price = price.value
                    this.currency = price.currency
                }
                this.coordinate = coord
                this.isNoLocation = (coord == null)
            }
        }
    }

    /** End ("yyyy-MM-dd HH:mm", null when it cannot be derived) and duration sent for a booked item. */
    private data class BookedSpan(val end: String?, val duration: Double?)

    /**
     * An explicit host end is kept as-is. Otherwise the end is
     * min(start + duration, 23:59) on the start's wall-clock day; a clamped span
     * reports the minutes it covers (22:30 + 180 → 23:59, 89).
     */
    private fun bookedSpan(item: SegmentActivityItem): BookedSpan {
        if (!item.endDatetime.isNullOrBlank()) return BookedSpan(item.endDatetime, item.duration)
        val start = item.startDatetime?.takeIf { it.length >= DATETIME_TEXT_LENGTH }
        val minutes = ReservedActivityDuration.knownMinutes(item.duration)
        if (start == null || minutes == null) return BookedSpan(null, item.duration)

        val endTime = TimeSpanRule.endKeepingDuration(minutes, start.substring(TIME_OFFSET, DATETIME_TEXT_LENGTH))
        val end = "${start.take(DATE_TEXT_LENGTH)} $endTime"
        val covered = TimeSpanRule.knownMinutes(start, end) ?: 0
        return BookedSpan(end, if (covered < minutes) covered.toDouble() else item.duration)
    }

    private companion object {
        const val DATE_TEXT_LENGTH = 10
        const val TIME_OFFSET = 11
        const val DATETIME_TEXT_LENGTH = 16
    }
}
