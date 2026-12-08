package com.tripian.trpcore.ui.splash

import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.tripian.one.api.users.model.LoginResponse
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.analytics.TRPAnalyticsEvent
import com.tripian.trpcore.analytics.TRPAnalyticsParam
import com.tripian.trpcore.analytics.TRPAnalyticsScreen
import com.tripian.trpcore.base.BaseViewModel
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.LightLoginHandoff
import com.tripian.trpcore.domain.model.itinerary.ItineraryCoordinate
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem
import com.tripian.trpcore.domain.model.itinerary.SegmentActivityPrice
import com.tripian.trpcore.domain.model.itinerary.SegmentDestinationItem
import com.tripian.trpcore.domain.usecase.timeline.LookupTourProductUseCase
import com.tripian.trpcore.repository.TimelineRepository
import com.tripian.trpcore.repository.TripRepository
import com.tripian.trpcore.ui.createtrip.TripDisplay
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.repository.experience.ExperienceRepository
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.event.SingleLiveEvent
import com.tripian.trpcore.util.extensions.PLACEHOLDER_DURATION
import com.tripian.trpcore.util.extensions.PLACEHOLDER_END_TIME
import com.tripian.trpcore.util.extensions.PLACEHOLDER_START_TIME
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

private const val TRIP_END_PADDING_DAYS = 5
private const val LANGUAGE_LOAD_TIMEOUT_MS = 30_000L
private const val LANGUAGE_LOAD_ATTEMPTS = 2

/**
 * Entry-point ViewModel used when the SDK is started from a host app (e.g. the
 * Nexus Capacitor bridge launches [ACSplash] with the user's reservations).
 *
 * Flow: light login (no email/password) → build an [ItineraryWithActivities]
 * from the reservations → the Activity hands off to the SDK timeline via
 * TRPCore.startWithItinerary.
 *
 * Per reservation the trip range comes from the service `Date`; the `detailURL`
 * carries `destinationID` and `productID`, and its `startDate`/`endDate` are the
 * host site's search window (they move with today), used only when `Date` is
 * missing. Destination resolution priority:
 *   1. product-lookup (productId + providerId) → TourProduct (cityId + coordinate)
 *   2. fallback: destinationID → Tripian cityId (juniper) → city centre coordinate
 * Each reservation becomes a booked-activity [SegmentActivityItem] (tripItems) and
 * contributes its city as a [SegmentDestinationItem] (one per unique city). Each
 * destination keeps its own cityId so TRPCore creates the timeline without
 * re-resolving. The stored tripHash (if any) is carried via `tripianHash`.
 */
class ACSplashVM @Inject constructor(
    private val doLightLogin: DoLightLogin,
    private val tripRepository: TripRepository,
    private val timelineRepository: TimelineRepository,
    private val lookupTourProductUseCase: LookupTourProductUseCase,
    private val preferences: Preferences
) : BaseViewModel() {

    /** Emitted once the itinerary is built; the Activity calls startWithItinerary. */
    val onItineraryReady = SingleLiveEvent<ItineraryWithActivities>()

    /**
     * Emitted when there are no reservations and the host allows creating a trip
     * from scratch ([com.tripian.trpcore.base.host.HostStrategy.createsTimelineFromScratchOnEmpty]);
     * the Activity opens the native city-selection flow.
     */
    val onShowCreateTrip = SingleLiveEvent<Unit>()

    /**
     * Emitted (instead of [onShowCreateTrip]) when the user already has at least
     * one not-past timeline; the Activity opens the native "My Trips" list.
     */
    val onShowMyTrips = SingleLiveEvent<Unit>()

    private var itineraryHandedOff = false

    /** Prepares the opening; a splash recreated after the itinerary was handed off does not prepare again. */
    override fun onViewCreated(savedInstanceState: Bundle?) {
        super.onViewCreated(savedInstanceState)
        TRPAnalytics.screen(TRPAnalyticsScreen.SPLASH)
        showFullScreenLoaderNoText()
        if (!itineraryHandedOff) prepare()
    }

    private fun prepare() {
        val uniqueId = arguments?.getString("uniqueId")
        val firstName = arguments?.getString("name")?.takeIf { it.isNotBlank() }
        val lastName = arguments?.getString("lastName")?.takeIf { it.isNotBlank() }
        arguments?.getString("language")?.takeIf { it.isNotBlank() }?.let {
            miscRepository.changeLanguage(it)
        }

        viewModelScope.launch {
            val languagesLoaded = async { loadLanguagesWithRetry() }
            runCatching {
                val session = doLightLogin(
                    DoLightLogin.Params(
                        firstName = firstName,
                        lastName = lastName,
                        uniqueId = uniqueId
                    )
                )
                TRPAnalytics.log(TRPAnalyticsEvent.LOGIN_SUCCESS)
                session to buildItinerary()
            }.onSuccess { (session, itinerary) ->
                logSdkOpened(itinerary)
                if (itinerary != null) {
                    handOffLogin(uniqueId, session)
                    itineraryHandedOff = true
                    onItineraryReady.value = itinerary
                } else if (TRPCore.host.createsTimelineFromScratchOnEmpty()) {
                    // No reservations → host policy: show the user's existing
                    // not-past timelines if any, otherwise the create-trip flow.
                    // Light login already ran above. A fetch failure falls back
                    // to create (never errors the SDK).
                    val notPast = runCatching {
                        TripDisplay.notPast(timelineRepository.getUserTimelinesAsync())
                    }.getOrDefault(emptyList())
                    languagesLoaded.await()
                    hideLottieLoading()
                    handOffLogin(uniqueId, session)
                    if (notPast.isNotEmpty()) {
                        timelineRepository.cachedUserTimelines = notPast
                        onShowMyTrips.call()
                    } else {
                        onShowCreateTrip.call()
                    }
                } else {
                    fail("No resolvable destination in reservations")
                }
            }.onFailure { t ->
                fail((t as? ErrorModel)?.errorDesc ?: t.message ?: "Failed to start")
            }
        }
    }

    /**
     * Lets the timeline opened next reuse this login instead of signing the same identity in
     * again, bound to the token [session] returned for that identity.
     */
    private fun handOffLogin(uniqueId: String?, session: LoginResponse) {
        LightLoginHandoff.shared.mark(
            doLightLogin.resolveUniqueId(uniqueId),
            session.data?.idToken,
            session.data?.expiresIn
        )
    }

    /**
     * Waits for the active language's translations with the timeline's policy
     * (30 s, one retry); returns `false` instead of failing so the splash never hangs.
     */
    private suspend fun loadLanguagesWithRetry(): Boolean {
        repeat(LANGUAGE_LOAD_ATTEMPTS) {
            val loaded = try {
                withTimeoutOrNull(LANGUAGE_LOAD_TIMEOUT_MS) {
                    miscRepository.waitForLanguagesLoadedAsync()
                } ?: false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (loaded && miscRepository.isLanguagesLoaded) return true
        }
        return false
    }

    private fun fail(message: String) {
        hideLottieLoading()
        TRPCore.notifyError(message)
        TRPAnalytics.log(
            TRPAnalyticsEvent.SDK_CLOSED,
            mapOf(TRPAnalyticsParam.SCREEN_NAME to TRPAnalyticsScreen.SPLASH)
        )
        finishActivity()
    }

    private fun logSdkOpened(itinerary: ItineraryWithActivities?) {
        val entry = when {
            itinerary == null -> "empty"
            itinerary.tripianHash.isNullOrEmpty() -> "create"
            else -> "resume"
        }
        TRPAnalytics.log(
            TRPAnalyticsEvent.SDK_OPENED,
            mapOf(
                TRPAnalyticsParam.ENTRY to entry,
                TRPAnalyticsParam.RESERVATION_COUNT to (itinerary?.tripItems?.size ?: 0),
                TRPAnalyticsParam.TRIP_HASH to itinerary?.tripianHash
            )
        )
    }

    /**
     * Parse the reservations JSON. Each reservation becomes a booked-activity
     * tripItem and contributes its (de-duplicated) city as a destination.
     */
    private suspend fun buildItinerary(): ItineraryWithActivities? {
        val reservationsJson = arguments?.getString("reservations") ?: return null
        val reservations = runCatching {
            Gson().fromJson(reservationsJson, Array<NexusReservationDto>::class.java)?.toList()
        }.getOrNull().orEmpty()
        if (reservations.isEmpty()) return null

        // Populate the city cache so getCachedCityById() can resolve centres.
        tripRepository.prefetchCitiesAsync()

        val destinations = LinkedHashMap<Int, SegmentDestinationItem>()
        val activities = mutableListOf<SegmentActivityItem>()
        val startDates = mutableListOf<String>()
        val endDates = mutableListOf<String>()

        val parsed = reservations.map { r ->
            val uri = r.detailURL?.let { raw -> runCatching { Uri.parse(raw) }.getOrNull() }
            val startDate = uri?.getQueryParameter("startDate")
            val endDate = uri?.getQueryParameter("endDate")
            val serviceDate = r.date?.takeIf { it.length >= 10 }?.take(10)
            (serviceDate ?: startDate ?: endDate)?.let { startDates.add(it) }
            (serviceDate ?: endDate ?: startDate)?.let { endDates.add(it) }
            ParsedReservation(
                dto = r,
                startDate = startDate,
                endDate = endDate,
                serviceDate = serviceDate,
                productId = r.catalogueProductId
                    ?: uri?.getQueryParameter("productID")
                    ?: uri?.getQueryParameter("productId"),
                zoneId = r.zoneId
                    ?: uri?.getQueryParameter("destinationID")?.takeIf { it.isNotBlank() }
                    ?: uri?.getQueryParameter("destinationId")?.takeIf { it.isNotBlank() }
            )
        }

        val outcomes = ReservationLookups.resolveAll(
            requests = parsed.map { ReservationLookups.Request(it.productId, it.zoneId) },
            lookupProduct = { productId ->
                ProductLookupOutcome.of(
                    runCatching {
                        lookupTourProductUseCase(
                            LookupTourProductUseCase.Params(
                                providerId = TRPCore.provider.id,
                                productId = productId
                            )
                        )
                    }
                )
            },
            lookupZone = { zoneId ->
                ZoneCityLookup.of(ExperienceRepository.lookupCityIdFromDestination(zoneId))
            },
            cityListLoaded = tripRepository::hasCachedCities,
            findCity = tripRepository::getCachedCityById,
            awaitCityListRefresh = { tripRepository.awaitPendingCityRefresh() }
        )

        parsed.zip(outcomes).forEach { (reservation, outcome) ->
            val r = reservation.dto
            val startDate = reservation.startDate
            val endDate = reservation.endDate
            val serviceDate = reservation.serviceDate
            val url = r.detailURL
            val productId = reservation.productId
            val lookup = outcome.lookup
            val product = lookup.product
            val placement = outcome.placement
            val unresolved = lookup.failed || placement.unresolved
            val cityId = placement.cityId
            if (cityId == null && !unresolved) return@forEach

            val city = placement.city
            val center = city?.coordinate
            val loc = product?.locations?.firstOrNull()
            // Activity coordinate: ONLY the product's real location. When absent,
            // it stays null → the activity renders as "no exact location" instead
            // of falling back to the city centre.
            val locLat = loc?.lat
            val locLng = loc?.lon
            val activityCoord = if (locLat != null && locLng != null && !(locLat == 0.0 && locLng == 0.0)) {
                ItineraryCoordinate(locLat, locLng)
            } else null
            // The destination (city) still needs a centre coordinate for the timeline.
            val centerLat = center?.lat ?: activityCoord?.lat
            val centerLng = center?.lng ?: activityCoord?.lng
            if (cityId == null || centerLat == null || centerLng == null) {
                if (!unresolved) return@forEach
            } else if (!destinations.containsKey(cityId)) {
                // Destination — one per unique city, placed at the city centre.
                destinations[cityId] = SegmentDestinationItem(
                    title = city?.name ?: product?.title.orEmpty(),
                    coordinate = "$centerLat,$centerLng",
                    cityId = cityId,
                    dates = listOfNotNull(serviceDate ?: startDate, serviceDate ?: endDate).distinct().ifEmpty { null },
                    countryName = city?.country?.name
                )
            }

            // Booked activity — one per reservation.
            val priceValue = product?.currentPrice ?: product?.price ?: r.amountClient
            val price = priceValue?.let {
                SegmentActivityPrice(currency = product?.currency ?: r.currencyClient ?: "EUR", value = it)
            }
            val imageUrl = product?.images?.firstOrNull { it.isCover == true }?.url
                ?: product?.images?.firstOrNull()?.url
                ?: r.nexusBookingInformation?.coverImageUrl
            // Each reservation sits on ITS OWN date (TripService.Date), not the
            // shared trip-range startDate — otherwise both land on day one.
            val timing = activityTiming(r, startDate, product?.duration)
            activities.add(
                SegmentActivityItem(
                    activityId = productId ?: product?.productId,
                    bookingId = r.locator,
                    title = product?.title ?: r.title,
                    imageUrl = imageUrl,
                    description = product?.description ?: r.nexusBookingInformation?.description,
                    startDatetime = timing.start,
                    endDatetime = timing.end,
                    coordinate = activityCoord,
                    cancellation = r.nexusBookingInformation?.cancellationPolicyDescription,
                    adultCount = r.paxAdults ?: 1,
                    childCount = (r.paxChildren ?: 0) + (r.paxBabies ?: 0),
                    bookingUrl = url,
                    duration = timing.duration,
                    price = price,
                    cityId = cityId,
                    cityName = city?.name,
                    countryName = city?.country?.name,
                    lineId = r.juniperLineId,
                    productLookupFailed = unresolved
                )
            )
        }

        // Host policy: the stored tripHash to resume (null when the host passes its own).
        val storedHash = TRPCore.host.storedTripHash(preferences)
        if (!ReservationItineraryGate.canOpen(destinations.size, activities.size, storedHash)) return null

        val start = startDates.minOrNull()
        val end = (endDates.maxOrNull() ?: start)?.let { plusDaysUtc(it, TRIP_END_PADDING_DAYS) }

        return ItineraryWithActivities(
            startDatetime = toDatetime(start, "00:00"),
            endDatetime = toDatetime(end, "23:59"),
            uniqueId = arguments?.getString("uniqueId").orEmpty(),
            tripianHash = storedHash,
            destinationItems = destinations.values.toList(),
            tripItems = activities
        )
    }

    private data class ParsedReservation(
        val dto: NexusReservationDto,
        val startDate: String?,
        val endDate: String?,
        val serviceDate: String?,
        val productId: String?,
        val zoneId: String?
    )

    /** Normalize a "yyyy-MM-dd" date (or null) into the SDK's "yyyy-MM-dd HH:mm". */
    private fun toDatetime(date: String?, time: String): String {
        val d = date?.takeIf { it.isNotBlank() }
        return when {
            d == null -> "${today()} $time"
            d.length >= 16 && d.contains(' ') -> d
            else -> "${d.take(10)} $time"
        }
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /**
     * Shifts a "yyyy-MM-dd" date by [days] on the UTC Gregorian calendar,
     * returning "yyyy-MM-dd". Returns [date] unchanged when it cannot be parsed.
     */
    private fun plusDaysUtc(date: String, days: Int): String = runCatching {
        val utc = TimeZone.getTimeZone("UTC")
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = utc
            isLenient = false
        }
        val calendar = GregorianCalendar(utc).apply {
            time = format.parse(date)!!
            add(Calendar.DAY_OF_MONTH, days)
        }
        format.format(calendar.time)
    }.getOrDefault(date)

    /**
     * Converts a reservation date — e.g. "2026-07-02T20:30:00" (ISO) or
     * "2026-07-02 20:30" or "2026-07-02" — into the SDK's "yyyy-MM-dd HH:mm".
     * Returns null when the date part is missing/malformed.
     */
    private data class ActivityTiming(val start: String?, val end: String?, val duration: Double?)

    /**
     * Start/end/duration of a reservation. A reservation whose meeting time the host
     * has not assigned yet (MeetingTimeAssigned == false) becomes a pending all-day
     * slot (00:00–23:59, duration -1) instead of a midnight placeholder. With a known
     * product duration the end is left null so the SDK derives it; otherwise the end
     * stays on the start slot so the segment does not span to the trip end.
     */
    private fun activityTiming(
        r: NexusReservationDto,
        tripStartDate: String?,
        productDuration: Double?
    ): ActivityTiming {
        val start = reservationDatetime(r.date) ?: tripStartDate?.let { "${it.take(10)} 09:00" }
        val day = start?.take(10)
        if (r.meetingTimeAssigned == false && day != null) {
            return ActivityTiming(
                start = "$day $PLACEHOLDER_START_TIME",
                end = "$day $PLACEHOLDER_END_TIME",
                duration = PLACEHOLDER_DURATION
            )
        }
        return ActivityTiming(
            start = start,
            end = if (productDuration != null) null else start,
            duration = productDuration
        )
    }

    private fun reservationDatetime(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (s.length < 10) return null
        val datePart = s.take(10)
        if (datePart[4] != '-' || datePart[7] != '-') return null
        val timePart = if (s.length >= 16 && (s[10] == 'T' || s[10] == ' ')) {
            s.substring(11, 16)
        } else {
            "09:00"
        }
        return "$datePart $timePart"
    }
}
