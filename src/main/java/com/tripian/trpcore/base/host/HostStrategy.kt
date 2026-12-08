package com.tripian.trpcore.base.host

import androidx.annotation.DrawableRes
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelineSegmentSettings
import com.tripian.one.api.tour.model.TourProduct
import com.tripian.trpcore.R
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem
import com.tripian.trpcore.domain.model.itinerary.SegmentFavoriteItem
import com.tripian.trpcore.util.FormatUtils
import com.tripian.trpcore.util.Preferences

/**
 * HostStrategy — per-host integration policy (Strategy + Open/Closed principle).
 *
 * The base class encodes the ORIGINAL SDK behavior (Civitatis). When a new host
 * needs different behavior at one of these extension points it subclasses this
 * type and overrides ONLY the methods that differ — there are no host `if`
 * branches anywhere in the SDK, and adding a new customer never means editing an
 * existing call site. Register the active strategy on [com.tripian.trpcore.base.TRPCore.host];
 * the default instance is plain [HostStrategy].
 *
 * @see NexusHostStrategy
 */
open class HostStrategy {

    /**
     * Resolves the timeline's city id. Default: the SDK's coordinate/name based
     * resolution via [defaultResolver]. A host that already resolves cityIds
     * upstream returns its trusted value and skips resolution.
     */
    open fun resolveTimelineCityId(
        itinerary: ItineraryWithActivities,
        defaultResolver: () -> Int
    ): Int = defaultResolver()

    /**
     * Whether the timeline can be created straight from the itinerary, skipping
     * the cities/resolve round-trip. Default: false → the SDK resolves the
     * destination coordinates first.
     */
    open fun createsTimelineWithoutCityResolution(
        itinerary: ItineraryWithActivities
    ): Boolean = false

    /**
     * Transform a raw activity identifier (from a tapped timeline segment / step,
     * or an activity-listing product) into the id the host's detail screen expects.
     * Default: identity. A host whose detail endpoint keys on a different format
     * overrides this. MUST be idempotent — it is applied centrally in
     * [com.tripian.trpcore.base.TRPCore.notifyActivityDetailRequested], and some
     * call sites (e.g. activity listing) may pass an already-transformed id.
     */
    open fun activityDetailIdFromRaw(rawId: String): String = rawId

    /**
     * The product identifier to hand the host when an activity is tapped for its
     * detail. Delegates to [activityDetailIdFromRaw] so listing taps and timeline
     * segment/step taps share one transformation.
     */
    open fun activityDetailId(product: TourProduct): String =
        activityDetailIdFromRaw(product.productId.ifEmpty { product.id })

    /**
     * Drawable used for an activity image when there is no source URL or it fails
     * to load. Default: the SDK's generic placeholder. A branded host overrides
     * this with its own logo.
     */
    @get:DrawableRes
    open val activityImageFallback: Int
        get() = R.drawable.trp_bg_place_holder_image

    /**
     * Anchors a booked-activity segment to a city. Default: leave [settings]
     * cityId unset so the server resolves it from the coordinate.
     */
    open fun anchorBookedActivityCityId(
        settings: TimelineSegmentSettings,
        item: SegmentActivityItem
    ) {
        /* default: server resolves the city from the coordinate */
    }

    /**
     * Builds the activity name→cityId map used by initial sync. Default: the
     * SDK's coordinate-based resolution via [defaultResolver].
     */
    open suspend fun resolveActivityCityMap(
        tripItems: List<SegmentActivityItem>,
        favouriteItems: List<SegmentFavoriteItem>,
        existing: Map<String, Int>,
        defaultResolver: suspend () -> Map<String, Int>
    ): Map<String, Int> = defaultResolver()

    /**
     * The tripHash to resume on launch when the host does not pass one itself.
     * Default: null — the host supplies its own hash.
     */
    open fun storedTripHash(preferences: Preferences): String? = null

    /** Persists the just-created tripHash. Default: no-op (the host owns the hash). */
    open fun onTimelineCreated(preferences: Preferences, tripHash: String) {
        /* default: nothing to persist */
    }

    /** Forgets any stored tripHash. Default: no-op. */
    open fun clearStoredTripHash(preferences: Preferences) {
        /* default: nothing stored */
    }

    /**
     * Whether to delete + recreate the timeline when its stored date range does
     * not overlap the new itinerary. Default: false → keep the existing timeline.
     */
    open fun recreatesTimelineOnDateMismatch(timeline: Timeline): Boolean = false

    /**
     * Whether to show the native "create trip from scratch" city/date picker when
     * the host opens the SDK with no reservations. Default: false → the SDK keeps
     * its original behavior (error + dismiss). A host that supports manual trip
     * creation overrides this to true.
     */
    open fun createsTimelineFromScratchOnEmpty(): Boolean = false

    /**
     * Whether the SDK shows its onboarding bottom sheet on the timeline. Default:
     * true. A host that has its own onboarding (or wants none) overrides to false.
     */
    open fun showsOnboarding(): Boolean = true

    /**
     * Whether the activity-listing screen shows the category filter strip.
     * Default: true. A host can hide it (e.g. while categories are unsupported).
     */
    open fun showsActivityCategories(): Boolean = true

    /**
     * Whether the post-load availability sweep (`tour-api/schedule-bulk`) runs.
     * Default: true. A host can disable it to avoid the batch availability call.
     */
    open fun runsAvailabilitySweep(): Boolean = true

    /**
     * Whether the timeline map draws the day's route (walking and driving legs)
     * between its located items. Default: false → markers only.
     */
    open fun drawsRoutesOnMap(): Boolean = false

    /**
     * Whether the timeline lists every segment and plan step of a day as one flat,
     * time-ordered sequence with route legs between consecutive rows, instead of a
     * smart-recommendations card per itinerary segment. Default: false → card layout.
     */
    open fun usesFlatTimeline(): Boolean = false

    /**
     * Currency code used when a displayed price or the timeline start has no currency
     * of its own. Default: always "EUR", regardless of [sdkCurrency].
     */
    open fun fallbackCurrency(sdkCurrency: String): String = "EUR"

    /**
     * Price text shown on timeline and activity cards. [currency] is the price's
     * own code; blank or null falls back to [fallbackCurrency]. Default: two decimals
     * with a comma separator and the symbol from [FormatUtils.formatPriceWithCurrency].
     */
    open fun formatPrice(price: Double, currency: String?, sdkCurrency: String): String =
        FormatUtils.formatPriceWithCurrency(price, currency?.takeIf { it.isNotBlank() } ?: fallbackCurrency(sdkCurrency))

    /**
     * Price-range label on the activity filter screen. Default: the whole amount
     * with the currency symbol, EUR as a suffix and other symbols as a prefix;
     * [sdkCurrency] is not used.
     */
    open fun formatFilterPrice(price: Float, currency: String, sdkCurrency: String): String {
        val priceInt = price.toInt()
        val symbol = when (currency.uppercase()) {
            "EUR" -> "€"
            "USD" -> "$"
            "GBP" -> "£"
            "TRY" -> "₺"
            else -> currency
        }
        return if (currency.uppercase() == "EUR") {
            "$priceInt$symbol"
        } else {
            "$symbol$priceInt"
        }
    }
}
