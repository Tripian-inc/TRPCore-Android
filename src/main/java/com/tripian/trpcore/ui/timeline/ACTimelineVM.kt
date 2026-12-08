package com.tripian.trpcore.ui.timeline

import android.os.Bundle
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.mapbox.geojson.Point
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.cities.model.CityResolveData
import com.tripian.one.api.pois.model.Coordinate
import com.tripian.one.api.timeline.model.SegmentType
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.isGenerated
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.analytics.TRPAnalyticsEvent
import com.tripian.trpcore.analytics.TRPAnalyticsItemType
import com.tripian.trpcore.analytics.TRPAnalyticsParam
import com.tripian.trpcore.analytics.TRPAnalyticsScreen
import com.tripian.trpcore.base.ApiErrorMapper
import com.tripian.trpcore.base.BaseViewModel
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.DoLightLogin
import com.tripian.trpcore.domain.LightLoginHandoff
import com.tripian.trpcore.domain.model.MapStep
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.domain.model.itinerary.SegmentDestinationItem
import com.tripian.trpcore.domain.model.itinerary.SegmentFavoriteItem
import com.tripian.trpcore.domain.model.timeline.AddPlanData
import com.tripian.trpcore.domain.model.timeline.AddPlanTimeRules
import com.tripian.trpcore.domain.model.timeline.AddPlanMode
import com.tripian.trpcore.domain.model.timeline.MapMarkersMode
import com.tripian.trpcore.domain.model.timeline.PlannedActivitySource
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.StepRouteInfo
import com.tripian.trpcore.domain.model.timeline.FlatRouteChain
import com.tripian.trpcore.domain.model.timeline.generatedWithoutPois
import com.tripian.trpcore.domain.model.timeline.planFor
import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem
import com.tripian.trpcore.domain.model.timeline.TransitionInfo
import com.tripian.trpcore.domain.model.timeline.generateDateRange
import com.tripian.trpcore.domain.model.timeline.plannedActivities
import com.tripian.trpcore.domain.model.timeline.plannedActivityIdsByDay
import com.tripian.trpcore.domain.model.timeline.plannedPoiIdsByDay
import com.tripian.trpcore.domain.model.timeline.toApiDateString
import com.tripian.trpcore.domain.model.timeline.toDate
import com.tripian.trpcore.domain.usecase.timeline.CreateSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.CreateTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.DeleteSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.DeleteStepUseCase
import com.tripian.trpcore.domain.usecase.timeline.FetchTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.GetTimelineStepRoutesUseCase
import com.tripian.trpcore.domain.usecase.timeline.ResolveCitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.SegmentTimeRange
import com.tripian.trpcore.domain.usecase.timeline.SegmentTimeRangeAdjustment
import com.tripian.trpcore.domain.usecase.timeline.UpdateSegmentTimeUseCase
import com.tripian.trpcore.domain.usecase.timeline.UpdateStepTimeUseCase
import com.tripian.trpcore.domain.usecase.timeline.WaitForGenerationUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.AddMissingBookedActivitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.BookedActivityPairing
import com.tripian.trpcore.domain.usecase.timeline.sync.ObsoleteSegmentSelector
import com.tripian.trpcore.domain.usecase.timeline.sync.SyncBookedActivityTimesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.DetectReservedToBookedTransitionUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.RemoveObsoleteSegmentsUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.ResolveCityIdsForActivitiesUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.SyncReservedToBookedUseCase
import com.tripian.trpcore.domain.usecase.timeline.sync.UpdateDateRangeUseCase
import com.tripian.trpcore.repository.CityResolveResult
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.sdk.TRPCoreErrorCode
import com.tripian.trpcore.ui.timeline.adapter.MapBottomItem
import com.tripian.trpcore.util.ActivityIdFormat
import com.tripian.trpcore.util.AlertType
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.ui.timeline.addplan.TimePickerHints
import com.tripian.trpcore.util.DeletedActivitiesStore
import com.tripian.trpcore.util.LanguageConst
import java.util.concurrent.TimeUnit
import com.tripian.trpcore.util.extensions.applyScheduledPrice
import com.tripian.trpcore.util.extensions.cityNameKey
import com.tripian.trpcore.util.extensions.isFlexibleActivity
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.TimeSpanRule
import com.tripian.trpcore.util.extensions.hideLoading
import com.tripian.trpcore.util.extensions.showLoading
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import javax.inject.Inject

/**
 * ACTimelineVM
 * ViewModel for the Timeline screen
 */
class ACTimelineVM @Inject constructor(
    private val doLightLogin: DoLightLogin,
    private val fetchTimelineUseCase: FetchTimelineUseCase,
    private val createTimelineUseCase: CreateTimelineUseCase,
    private val createSegmentUseCase: CreateSegmentUseCase,
    private val waitForGenerationUseCase: WaitForGenerationUseCase,
    private val deleteSegmentUseCase: DeleteSegmentUseCase,
    private val deleteStepUseCase: DeleteStepUseCase,
    private val updateStepTimeUseCase: UpdateStepTimeUseCase,
    private val updateSegmentTimeUseCase: UpdateSegmentTimeUseCase,
    private val getTimelineStepRoutesUseCase: GetTimelineStepRoutesUseCase,
    private val resolveCitiesUseCase: ResolveCitiesUseCase,
    private val tripRepository: com.tripian.trpcore.repository.TripRepository,
    private val timelineRepository: com.tripian.trpcore.repository.TimelineRepository,
    private val preferences: Preferences,
    private val resolveCityIdsForActivitiesUseCase: ResolveCityIdsForActivitiesUseCase,
    private val detectReservedToBookedTransitionUseCase: DetectReservedToBookedTransitionUseCase,
    private val syncReservedToBookedUseCase: SyncReservedToBookedUseCase,
    private val addMissingBookedActivitiesUseCase: AddMissingBookedActivitiesUseCase,
    private val syncBookedActivityTimesUseCase: SyncBookedActivityTimesUseCase,
    private val updateDateRangeUseCase: UpdateDateRangeUseCase,
    private val removeObsoleteSegmentsUseCase: RemoveObsoleteSegmentsUseCase,
    private val availabilityCheckManager: com.tripian.trpcore.domain.manager.AvailabilityCheckManager,
    private val mapItemMapper: com.tripian.trpcore.ui.timeline.mapper.MapItemMapper,
    private val displayItemBuilder: com.tripian.trpcore.ui.timeline.mapper.TimelineDisplayItemBuilder
) : BaseViewModel() {

    // =====================
    // LIVEDATA
    // =====================

    private val _timeline = MutableLiveData<Timeline>()
    val timeline: LiveData<Timeline> = _timeline

    private val _displayItems = MutableLiveData<List<TimelineDisplayItem>>()
    val displayItems: LiveData<List<TimelineDisplayItem>> = _displayItems

    private val _availableDays = MutableLiveData<List<Date>>()
    val availableDays: LiveData<List<Date>> = _availableDays

    private val _selectedDayIndex = MutableLiveData(0)
    val selectedDayIndex: LiveData<Int> = _selectedDayIndex

    private val _cities = MutableLiveData<List<City>>()
    val cities: LiveData<List<City>> = _cities

    private val _isMapMode = MutableLiveData(false)
    val isMapMode: LiveData<Boolean> = _isMapMode

    private val _showAddPlanSheet = MutableLiveData<Boolean>()
    val showAddPlanSheet: LiveData<Boolean> = _showAddPlanSheet

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val _mapSteps = MutableLiveData<List<MapStep>>()
    val mapSteps: LiveData<List<MapStep>> = _mapSteps

    private val _mapBottomItems = MutableLiveData<List<MapBottomItem>>()
    val mapBottomItems: LiveData<List<MapBottomItem>> = _mapBottomItems

    private val _launchPoiSelection = MutableLiveData<AddPlanData?>()
    val launchPoiSelection: LiveData<AddPlanData?> = _launchPoiSelection

    private val _showNearMeButton = MutableLiveData(false)
    val showNearMeButton: LiveData<Boolean> = _showNearMeButton

    private val _savedPlansCount = MutableLiveData(0)
    val savedPlansCount: LiveData<Int> = _savedPlansCount

    // One-shot result of an inline change-time operation: true = success,
    // false = failure (sheet stays open for retry).
    private val _changeTimeFinished = MutableLiveData<Boolean?>()
    val changeTimeFinished: LiveData<Boolean?> = _changeTimeFinished

    private val _selectedCity = MutableLiveData<City?>()

    private val _showMainViewButton = MutableLiveData(false)
    val showMainViewButton: LiveData<Boolean> = _showMainViewButton

    private val _cityMarkers = MutableLiveData<List<MapStep>>()
    val cityMarkers: LiveData<List<MapStep>> = _cityMarkers

    private val _mapRoutes = MutableLiveData<List<StepRouteInfo>>(emptyList())
    val mapRoutes: LiveData<List<StepRouteInfo>> = _mapRoutes
    private var mapRoutesJob: Job? = null

    private val _mapMarkersMode = MutableLiveData(MapMarkersMode.STEP_MARKERS)
    val mapMarkersMode: LiveData<MapMarkersMode> = _mapMarkersMode

    // Route info cache - maps segmentIndex to route info list
    private val _routeInfoCache = mutableMapOf<Int, List<StepRouteInfo>>()

    private val conflictBannerDismissals = ConflictBannerDismissals()

    private val conflictBandReveal = ConflictBandReveal()

    private val _routeInfoUpdated = MutableLiveData<Int?>()
    val routeInfoUpdated: LiveData<Int?> = _routeInfoUpdated

    /** Flat timeline: route legs per [FlatRouteChain.key], and the requests in flight. */
    private val flatRouteCache = mutableMapOf<String, List<StepRouteInfo>>()
    private val flatRouteJobs = mutableMapOf<String, Job>()

    /** Plans already reported as generated without places, so each alerts once. */
    private val emptyRecommendationPlanIds = mutableSetOf<String>()

    private val usesFlatTimeline: Boolean
        get() = TRPCore.host.usesFlatTimeline()

    // No cities available state - shown when all destinations have invalid cityId
    private val _noCitiesAvailable = MutableLiveData<Boolean>()
    val noCitiesAvailable: LiveData<Boolean> = _noCitiesAvailable

    // Partial unavailable alert event - contains list of invalid city names
    private val _showPartialUnavailableAlert = MutableLiveData<List<String>?>()
    val showPartialUnavailableAlert: LiveData<List<String>?> = _showPartialUnavailableAlert

    private val _showOnboarding = MutableLiveData<Boolean>()
    val showOnboarding: LiveData<Boolean> = _showOnboarding
    private var onboardingCompleted = false

    // Translations for the requested language are in memory: static texts laid
    // out before the fetch completed must be re-applied.
    private val _languagesReady = MutableLiveData<Boolean>()
    val languagesReady: LiveData<Boolean> = _languagesReady

    // Scroll to new segment event - contains plan.id to scroll to
    private val _scrollToNewSegmentPlanId = MutableLiveData<String?>()
    val scrollToNewSegmentPlanId: LiveData<String?> = _scrollToNewSegmentPlanId

    // Smart recommendation: emits the selected day index once the initial
    // segment create call succeeds.
    private val _smartSegmentCreated = MutableLiveData<Int?>()
    val smartSegmentCreated: LiveData<Int?> = _smartSegmentCreated

    fun clearSmartSegmentCreated() {
        _smartSegmentCreated.value = null
    }

    // Smart recommendation: emits the error message when the initial create fails.
    private val _smartCreateError = MutableLiveData<String?>()
    val smartCreateError: LiveData<String?> = _smartCreateError

    fun clearSmartCreateError() {
        _smartCreateError.value = null
    }

    // Smart recommendation: true while the initial create-segment call is in flight.
    private val _smartCreateInProgress = MutableLiveData<Boolean>()
    val smartCreateInProgress: LiveData<Boolean> = _smartCreateInProgress

    // Track existing plan IDs before creating new segment
    private var existingPlanIds: Set<String> = emptySet()

    // =====================
    // STATE
    // =====================

    private var _tripHash: String = ""
    val tripHash: String get() = _tripHash
    private var itinerary: ItineraryWithActivities? = null
    private var uniqueId: String? = null
    private var isLoggedIn: Boolean = false
    private var isLoginInProgress: Boolean = false
    private var hasMultipleCitiesInSelectedDay: Boolean = false

    /** Whether the selected day spans more than one city. */
    val hasMultipleCities: Boolean get() = hasMultipleCitiesInSelectedDay

    // Maps resolved city names (lowercase) to our system's cityIds.
    private val cityNameToIdMap = mutableMapOf<String, Int>()

    // Sync operations flag - ensures sync only runs once after initial fetch
    private var syncOperationsCompleted = false

    /**
     * Segment indices queued for background deletion (city removed from
     * itinerary, day outside trip range). Hidden from the timeline list
     * until the background DELETEs complete and the silent refresh reconciles.
     */
    private var pendingDeletionSegmentIndices: Set<Int> = emptySet()

    /** Closed from the start of the initial sync until its post-sync deletion has settled. */
    internal val syncGate = TimelineSyncGate()

    /**
     * True when the sync changed the server after the last successful timeline fetch, so the
     * indices on screen may no longer match the server's.
     */
    private var timelineStale = false

    /**
     * True once this view model has started the open flow (login, languages, fetch or create);
     * later view creations of a retained view model reattach to it instead of starting another.
     */
    private var openFlowStarted = false

    private val writesRunImmediately: Boolean
        get() = syncGate.isIdle && !timelineStale

    private val _openPlanEntry = MutableLiveData<PlanEntry?>()

    /** One-shot request to open a plan-add screen once the background sync has finished. */
    val openPlanEntry: LiveData<PlanEntry?> = _openPlanEntry

    // Onboarding is dispatched only once, after the first timeline load.
    private var onboardingDispatched = false

    // True once the initial day is auto-selected; later refreshes must not
    // override an explicit user selection.
    private var initialDayAutoSelected = false

    private var isShowingStepMarkersInMultiCity: Boolean = false
    private var selectedStepId: String? = null

    // =====================
    // LIFECYCLE
    // =====================

    override fun onViewCreated(savedInstanceState: Bundle?) {
        super.onViewCreated(savedInstanceState)
        if (openFlowStarted) {
            logTimelineScreen()
            return
        }
        openFlowStarted = true

        _tripHash = restoredTripHash(savedInstanceState)
        itinerary = arguments?.getParcelable(TRPCore.EXTRA_ITINERARY)
        uniqueId = arguments?.getString(TRPCore.EXTRA_UNIQUE_ID)
        logTimelineScreen()

        val language = arguments?.getString(TRPCore.EXTRA_APP_LANGUAGE)
        if (!language.isNullOrEmpty()) {
            TRPCore.core.appConfig.appLanguage = language
            miscRepository.changeLanguage(language)
        }

        val currencyFromIntent = arguments?.getString(TRPCore.EXTRA_APP_CURRENCY)
        val currencyFromPrefs = TRPCore.core.miscRepository.getSavedCurrency()

        val currencyInput = when {
            !currencyFromIntent.isNullOrEmpty() -> currencyFromIntent
            currencyFromPrefs.isNotEmpty() -> currencyFromPrefs
            else -> TRPCore.host.fallbackCurrency(TRPCore.core.appConfig.appCurrency)
        }

        val currencyCode = com.tripian.trpcore.util.CurrencyUtil.resolveCurrencyCode(currencyInput)
        TRPCore.core.appConfig.appCurrency = currencyCode
        TRPCore.core.trpRest.setCurrency(currencyCode)

        if (_tripHash.isEmpty()) {
            _tripHash = arguments?.getString(ARG_TRIP_HASH) ?: ""
        }

        performLightLoginInBackground()

        ensureLanguagesLoadedThenProceed()
    }

    override fun onSaveInstanceState(outState: Bundle?) {
        super.onSaveInstanceState(outState)
        if (_tripHash.isNotEmpty()) {
            outState?.putString(STATE_TRIP_HASH, _tripHash)
        }
    }

    /**
     * The timeline hash to open: the saved state's, then the launch intent's, so a timeline
     * created here is reopened after process death instead of the one the intent was launched with.
     */
    private fun restoredTripHash(savedInstanceState: Bundle?): String =
        savedInstanceState?.getString(STATE_TRIP_HASH)?.takeIf { it.isNotEmpty() }
            ?: arguments?.getString(TRPCore.EXTRA_TRIP_HASH)
            ?: ""

    private fun logTimelineScreen() {
        TRPAnalytics.screen(TRPAnalyticsScreen.TIMELINE, mapOf(TRPAnalyticsParam.TRIP_HASH to _tripHash))
    }

    /**
     * Ensures languages are loaded before proceeding with timeline operations.
     * If translations cannot be obtained within [LANGUAGE_RETRY_TIMEOUT_SECONDS],
     * dispatches [TRPCoreErrorCode.LANGUAGE_LOAD_FAILED] and closes the SDK.
     */
    private fun ensureLanguagesLoadedThenProceed() {
        if (miscRepository.isLanguagesLoaded) {
            _languagesReady.value = true
            showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
            proceedAfterLanguagesLoaded()
            return
        }

        showFullScreenLoaderNoText()
        attemptLanguageFetch(allowRetry = true)
    }

    /**
     * Drives the translation fetch with one explicit retry; the retry keeps
     * waiting on a still-running request and only re-requests after a failure
     * (see [MiscRepository.retryLanguagesAsync]).
     */
    private fun attemptLanguageFetch(allowRetry: Boolean) {
        viewModelScope.launch {
            try {
                val loaded = kotlinx.coroutines.withTimeout(
                    LANGUAGE_RETRY_TIMEOUT_SECONDS * 1000
                ) {
                    if (allowRetry) {
                        miscRepository.waitForLanguagesLoadedAsync()
                    } else {
                        miscRepository.retryLanguagesAsync()
                    }
                }
                if (loaded && miscRepository.isLanguagesLoaded) {
                    _languagesReady.value = true
                    waitForLoginThenProceed {
                        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
                        proceedAfterLanguagesLoaded()
                    }
                } else if (allowRetry) {
                    attemptLanguageFetch(allowRetry = false)
                } else {
                    failLanguageLoad("Translation fetch returned no data")
                }
            } catch (error: Throwable) {
                if (allowRetry) {
                    attemptLanguageFetch(allowRetry = false)
                } else {
                    failLanguageLoad(error.message ?: "Translation fetch failed")
                }
            }
        }
    }

    /**
     * Hides the loader, surfaces a typed [TRPCoreErrorCode.LANGUAGE_LOAD_FAILED]
     * to the host so it can react, and closes the SDK.
     */
    private fun failLanguageLoad(message: String) {
        hideLottieLoading()
        TRPCore.notifyError(message, TRPCoreErrorCode.LANGUAGE_LOAD_FAILED)
        finishActivity()
    }

    /**
     * Called after languages are loaded.
     * Applies the language, waits for the parallel light-login to finish,
     * then kicks off city resolution + the timeline fetch.
     */
    private fun proceedAfterLanguagesLoaded() {
        val language = arguments?.getString(TRPCore.EXTRA_APP_LANGUAGE)
        if (!language.isNullOrEmpty()) {
            miscRepository.changeLanguage(language)
        }

        waitForLoginThenProceed {
            resolveDestinationCitiesAndProceed()
        }
    }

    /**
     * Resolves destination cities and proceeds with timeline operations.
     * Called after login is complete (login runs in background when ACTimeline opens).
     * Host-provided cityIds are unreliable; resolution uses coordinates and names only.
     * If city resolution fails (cityId=0), shows error and closes SDK.
     */
    private fun resolveDestinationCitiesAndProceed() {
        val destinationItems = itinerary?.destinationItems

        if (destinationItems.isNullOrEmpty()) {
            proceedWithTimelineOperations()
            return
        }

        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")

        val resolvedCities = mutableListOf<City>()
        val unresolvedCoordinates = mutableListOf<Coordinate>()
        val unresolvedCityNames = mutableListOf<String>()

        destinationItems.forEach { item ->
            val city = item.getCoordinateObject()?.let { coord ->
                tripRepository.findCityByCoordinate(coord.lat, coord.lng)
            } ?: tripRepository.findCityByName(item.title, item.countryName)

            if (city != null) {
                resolvedCities.add(city)
            } else {
                item.getCoordinateObject()?.let { coord ->
                    unresolvedCoordinates.add(Coordinate().apply {
                        lat = coord.lat
                        lng = coord.lng
                    })
                }
                item.title?.let { unresolvedCityNames.add(it) }
            }
        }

        if (unresolvedCoordinates.isEmpty()) {
            val uniqueCities = resolvedCities.distinctBy { it.id }
            if (uniqueCities.isNotEmpty()) {
                _cities.value = uniqueCities
                updateItineraryWithResolvedCities(resolvedCities)
            }
            proceedWithTimelineOperations()
            return
        }

        viewModelScope.launch {
            runCatching {
                tripRepository.resolveCitiesByCoordinatesAsync(unresolvedCoordinates)
            }.onSuccess { result ->
                handleCityResolveResult(result, resolvedCities, unresolvedCityNames)
            }.onFailure {
                if (resolvedCities.isNotEmpty()) {
                    _cities.value = resolvedCities.distinctBy { it.id }
                    updateItineraryWithResolvedCities(resolvedCities)
                    proceedWithTimelineOperations()
                } else if (_tripHash.isNotEmpty()) {
                    val warningMsg = getLanguageForKey(LanguageConst.CITY_NOT_SUPPORTED)
                        .replace("%s", unresolvedCityNames.joinToString(", "))
                    showAlert(AlertType.WARNING, warningMsg)
                    proceedWithTimelineOperations()
                } else {
                    hideLoading()
                    val errorMsg = getLanguageForKey(LanguageConst.CITY_NOT_SUPPORTED)
                        .replace("%s", unresolvedCityNames.joinToString(", "))
                    TRPCore.notifyError(errorMsg)
                    TRPCore.closeSDK()
                }
            }
        }
    }

    /**
     * Handles city resolve result and decides whether to proceed or show error.
     */
    private fun handleCityResolveResult(
        result: CityResolveResult,
        cachedCities: MutableList<City>,
        fallbackCityNames: List<String>
    ) {
        when (result) {
            is CityResolveResult.Success -> {
                cachedCities.addAll(result.cities)
                val uniqueCities = cachedCities.distinctBy { it.id }
                _cities.value = uniqueCities
                updateItineraryWithResolvedCities(cachedCities)
                proceedWithTimelineOperations()
            }
            is CityResolveResult.PartialSuccess -> {
                cachedCities.addAll(result.cities)
                val uniqueCities = cachedCities.distinctBy { it.id }
                _cities.value = uniqueCities
                updateItineraryWithResolvedCities(cachedCities)

                val warningMsg = getLanguageForKey(LanguageConst.CITY_NOT_SUPPORTED)
                    .replace("%s", result.unresolvedCityNames.joinToString(", "))
                showAlert(AlertType.WARNING, warningMsg)

                proceedWithTimelineOperations()
            }
            is CityResolveResult.AllFailed -> {
                if (cachedCities.isNotEmpty()) {
                    _cities.value = cachedCities.distinctBy { it.id }
                    updateItineraryWithResolvedCities(cachedCities)
                    proceedWithTimelineOperations()
                } else if (_tripHash.isNotEmpty()) {
                    val warningMsg = getLanguageForKey(LanguageConst.CITY_NOT_SUPPORTED)
                        .replace("%s", fallbackCityNames.joinToString(", "))
                    showAlert(AlertType.WARNING, warningMsg)
                    proceedWithTimelineOperations()
                } else {
                    hideLoading()
                    _noCitiesAvailable.value = true
                }
            }
        }
    }

    /**
     * Updates itinerary.destinationItems with resolved cityIds and builds the
     * cityName → cityId mapping.
     */
    private fun updateItineraryWithResolvedCities(resolvedCities: List<City>) {
        val currentItinerary = itinerary ?: return

        val updatedDestinations = currentItinerary.destinationItems.map { item ->
            val matchingCity = item.getCoordinateObject()?.let { coord ->
                resolvedCities.find { city ->
                    city.coordinate?.let { c ->
                        kotlin.math.abs(c.lat - coord.lat) < 0.01 &&
                        kotlin.math.abs(c.lng - coord.lng) < 0.01
                    } ?: false
                }
            } ?: resolvedCities.find { it.name == item.title }

            if (matchingCity != null) {
                item.copy(cityId = matchingCity.id)
            } else {
                item
            }
        }

        itinerary = currentItinerary.copy(destinationItems = updatedDestinations)

        resolvedCities.forEach { city ->
            city.name?.takeIf { it.isNotBlank() }?.let { name ->
                cityNameToIdMap[name.cityNameKey()] = city.id
            }
        }
    }

    /**
     * Performs light login in background immediately when ACTimeline opens.
     * Runs in parallel with language loading and onboarding. Skipped when the splash that
     * opened this timeline has logged the same identity in and its session is still current
     * ([LightLoginHandoff]).
     */
    private fun performLightLoginInBackground() {
        if (isLoginInProgress || isLoggedIn) return
        if (LightLoginHandoff.shared.consume(
                doLightLogin.resolveUniqueId(uniqueId),
                doLightLogin.currentSessionToken()
            )
        ) {
            isLoggedIn = true
            return
        }

        isLoginInProgress = true
        _error.value = null

        viewModelScope.launch {
            runCatching { doLightLogin(DoLightLogin.Params(uniqueId = uniqueId)) }
                .onSuccess {
                    isLoggedIn = true
                    isLoginInProgress = false
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    isLoginInProgress = false
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "Login failed")
                }
        }
    }

    /**
     * Waits for light login to complete, then executes the callback.
     * If already logged in, executes immediately.
     * If login failed, still executes (error already shown).
     */
    private fun waitForLoginThenProceed(onLoginComplete: () -> Unit) {
        if (isLoggedIn) {
            onLoginComplete()
            return
        }

        if (!isLoginInProgress) {
            performLightLoginInBackground()
        }

        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (isLoggedIn || !isLoginInProgress) {
                onLoginComplete()
            } else {
                waitForLoginThenProceed(onLoginComplete)
            }
        }, 100)
    }

    /**
     * Continues with timeline operations after login.
     * Fetches if tripHash exists, resolves cities and creates from itinerary otherwise.
     */
    private fun proceedWithTimelineOperations() {
        updateSavedPlansCount()

        when {
            _tripHash.isNotEmpty() -> {
                fetchTimeline()
            }

            itinerary != null && TRPCore.host.createsTimelineWithoutCityResolution(itinerary!!) -> {
                // Host policy: destinations already carry trusted cityIds — create
                // the timeline WITHOUT re-resolving them.
                createTimelineFromItinerary()
            }

            itinerary != null -> {
                resolveCitiesAndCreateTimeline()
            }

            else -> {
                hideLoading()
                _error.value = getLanguageForKey(LanguageConst.COMMON_ERROR)
            }
        }
    }

    /**
     * Resolves city IDs from destination coordinates, then validates and creates timeline.
     * Host-provided cityIds are cleared first — they may be invalid.
     */
    private fun resolveCitiesAndCreateTimeline() {
        val destinations = itinerary!!.destinationItems.map { it.copy(cityId = null) }

        val coordinates = destinations.mapNotNull { destination ->
            destination.getCoordinateObject()?.let { coord ->
                Coordinate().apply {
                    lat = coord.lat
                    lng = coord.lng
                }
            }
        }

        if (coordinates.isEmpty()) {
            hideLoading()
            _error.value = getLanguageForKey(LanguageConst.COMMON_ERROR)
            return
        }

        showLoading()

        viewModelScope.launch {
            runCatching { resolveCitiesUseCase(ResolveCitiesUseCase.Params(coordinates)) }
                .onSuccess { resolvedCities ->
                    val updatedDestinations = updateDestinationsWithCityIds(destinations, resolvedCities)
                    itinerary = itinerary!!.copy(destinationItems = updatedDestinations)
                    validateAndCreateTimeline(updatedDestinations)
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    hideLoading()
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "City resolve failed")
                }
        }
    }

    /**
     * Match resolved cityIds back to destinations.
     * API returns cities in same order as request coordinates.
     */
    private fun updateDestinationsWithCityIds(
        destinations: List<SegmentDestinationItem>,
        resolvedCities: List<CityResolveData>
    ): List<SegmentDestinationItem> {
        return destinations.mapIndexed { index, destination ->
            val resolvedCity = resolvedCities.getOrNull(index)
            destination.copy(cityId = resolvedCity?.cityId)
        }
    }

    /**
     * Validates destinations and creates timeline with valid ones.
     */
    private fun validateAndCreateTimeline(destinations: List<SegmentDestinationItem>) {
        val (validDestinations, invalidDestinations) = validateDestinations(destinations)

        when {
            validDestinations.isEmpty() -> {
                hideLoading()
                _noCitiesAvailable.value = true
            }

            invalidDestinations.isNotEmpty() -> {
                val invalidCityNames = invalidDestinations.map { it.title }
                _showPartialUnavailableAlert.value = invalidCityNames
                createTimelineWithValidDestinations(validDestinations)
            }

            else -> {
                createTimelineFromItinerary()
            }
        }
    }

    /**
     * Validates destination cityIds.
     * Returns Pair(validDestinations, invalidDestinations)
     */
    private fun validateDestinations(
        destinations: List<SegmentDestinationItem>
    ): Pair<List<SegmentDestinationItem>, List<SegmentDestinationItem>> {
        val valid = destinations.filter { it.cityId != null && it.cityId > 0 }
        val invalid = destinations.filter { it.cityId == null || it.cityId <= 0 }
        return Pair(valid, invalid)
    }

    /**
     * Creates timeline with only valid destinations.
     * Called when some destinations have invalid cityId.
     */
    private fun createTimelineWithValidDestinations(validDestinations: List<SegmentDestinationItem>) {
        val modifiedItinerary = itinerary!!.copy(destinationItems = validDestinations)

        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
        _error.value = null

        viewModelScope.launch {
            runCatching { createTimelineUseCase(CreateTimelineUseCase.Params(modifiedItinerary)) }
                .onSuccess { timeline ->
                    _tripHash = timeline.tripHash ?: ""
                    if (_tripHash.isNotEmpty()) {
                        logTimelineCreated(modifiedItinerary)
                        TRPCore.notifyTimelineCreated(_tripHash)
                        // Host policy: persist the hash if the host manages it internally.
                        TRPCore.host.onTimelineCreated(preferences, _tripHash)
                        waitForTimelineGeneration()
                    } else {
                        processTimeline(timeline)
                        hideLottieLoading()
                    }
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "Timeline creation failed")
                    hideLottieLoading()
                }
        }
    }

    /**
     * Clears the partial unavailable alert event.
     * Should be called after the alert is shown to prevent re-showing on configuration change.
     */
    fun clearPartialUnavailableAlert() {
        _showPartialUnavailableAlert.value = null
    }

    /**
     * Clear scroll to new segment event after scrolling is done.
     */
    fun clearScrollToNewSegment() {
        _scrollToNewSegmentPlanId.value = null
    }

    /**
     * Updates the saved plans badge count via [getFilteredFavorites].
     * `timeline` is accepted for API compatibility but not consulted;
     * [getFilteredFavorites] reads `_timeline.value`.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun updateSavedPlansCount(timeline: Timeline? = null) {
        _savedPlansCount.value = getFilteredFavorites().size
    }

    // =====================
    // TIMELINE CREATION FROM ITINERARY
    // =====================

    /**
     * Creates timeline from ItineraryWithActivities: calls createTimeline,
     * stores the returned hash, polls generation, then displays the timeline.
     */
    private fun createTimelineFromItinerary() {
        val itineraryData = itinerary ?: return

        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
        _error.value = null

        viewModelScope.launch {
            resolveActivityCityIds(itineraryData, knownActivityIds = emptySet())
            val resolvedItinerary = itinerary ?: itineraryData
            runCatching { createTimelineUseCase(CreateTimelineUseCase.Params(resolvedItinerary)) }
                .onSuccess { timeline ->
                    _tripHash = timeline.tripHash ?: ""
                    if (_tripHash.isNotEmpty()) {
                        logTimelineCreated(resolvedItinerary)
                        TRPCore.notifyTimelineCreated(_tripHash)
                        // Host policy: persist the hash if the host manages it internally.
                        TRPCore.host.onTimelineCreated(preferences, _tripHash)
                        waitForTimelineGeneration()
                    } else {
                        processTimeline(timeline)
                        hideLottieLoading()
                    }
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "Timeline creation failed")
                    hideLottieLoading()
                }
        }
    }

    /**
     * Waits until timeline generation is complete
     */
    private fun waitForTimelineGeneration() {
        viewModelScope.launch {
            runCatching { waitForGenerationUseCase(WaitForGenerationUseCase.Params(_tripHash)) }
                .onSuccess { timeline ->
                    processTimeline(timeline)
                    hideLottieLoading()
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    hideLottieLoading()
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "Timeline generation failed")
                }
        }
    }

    // =====================
    // FETCH & REFRESH
    // =====================

    /**
     * Initial timeline fetch. Reuses the single-text loader from the language-load step.
     */
    fun fetchTimeline() {
        availabilityCheckManager.reset()
        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
        _error.value = null

        viewModelScope.launch {
            runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash)) }
                .onSuccess { timeline ->
                    timelineStale = false
                    val itineraryData = itinerary
                    when {
                        // Host policy: when the new reservations fall entirely
                        // outside the stored timeline's date range → drop the stored
                        // reference locally and create a fresh one. The old timeline
                        // is left on the server. Default hosts keep the existing one.
                        itineraryData != null &&
                            TRPCore.host.recreatesTimelineOnDateMismatch(timeline) &&
                            !timelineDatesOverlapItinerary(timeline, itineraryData) ->
                            recreateTimelineForNewDates()

                        !syncOperationsCompleted && itinerary != null ->
                            runInitialSyncThenFinalize(timeline)

                        else -> {
                            processTimeline(timeline)
                            hideLottieLoading()
                        }
                    }
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                    TRPCore.notifyError(errorModel.errorDesc ?: "Timeline fetch failed")
                    hideLottieLoading()
                }
        }
    }

    /**
     * True when the fetched timeline's own day range overlaps the itinerary's (inclusive), or
     * when either range is unknown; see [TimelineResumePolicy]. Logs the decision.
     */
    private fun timelineDatesOverlapItinerary(
        timeline: Timeline,
        itineraryData: ItineraryWithActivities
    ): Boolean {
        val existing = TimelineResumePolicy.timelineDayRange(timeline)
        val incoming = TimelineResumePolicy.itineraryDayRange(itineraryData)
        val decision = TimelineResumePolicy.decide(existing, incoming)
        Log.d(
            RECONCILE_LOG_TAG,
            "open decision=${decision.name.lowercase()} existing=${existing ?: "none"} incoming=${incoming ?: "none"}"
        )
        return decision == TimelineResumePolicy.Decision.RESUME
    }

    /**
     * Forgets the stored timeline locally and creates a new one for the new dates. The old
     * timeline stays on the server untouched.
     */
    private fun recreateTimelineForNewDates() {
        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
        _error.value = null
        viewModelScope.launch {
            TRPCore.host.clearStoredTripHash(preferences)
            _tripHash = ""
            createTimelineFromItinerary()
        }
    }

    fun refreshTimeline() {
        availabilityCheckManager.reset()
        com.tripian.trpcore.domain.manager.TimelineRefreshState.setRefreshing()
        showLottieLoading()
        clearRouteInfoCache()

        viewModelScope.launch {
            runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash)) }
                .onSuccess { timeline ->
                    processFetchedTimeline(timeline)
                    hideLottieLoading()
                    com.tripian.trpcore.domain.manager.TimelineRefreshState.setCompleted()
                    com.tripian.trpcore.domain.manager.TimelineRefreshState.setIdle()
                }
                .onFailure { t ->
                    val errorModel = t.toErrorModel()
                    hideLottieLoading()
                    com.tripian.trpcore.domain.manager.TimelineRefreshState
                        .setFailed(Throwable(errorModel.errorDesc ?: "Timeline refresh failed"))
                    com.tripian.trpcore.domain.manager.TimelineRefreshState.setIdle()
                }
        }
    }

    /**
     * Called when returning from the SavedPlans screen. Applies the cached
     * freshly-generated timeline when present; otherwise refreshes the
     * saved-plans badge only.
     */
    fun onReturnFromSavedPlans() {
        val cached = timelineRepository.consumeGeneratedTimeline(_tripHash)
        if (cached != null) {
            processTimeline(cached)
        } else {
            updateSavedPlansCount()
        }
    }

    /**
     * Called when returning from the AddPlan / manual listing flow after a segment
     * was created. Applies the cached freshly-generated timeline when present;
     * falls back to a refresh only when no cache is present.
     */
    fun onReturnFromAddPlan() {
        val cached = timelineRepository.consumeGeneratedTimeline(_tripHash)
        if (cached != null) {
            processTimeline(cached)
        } else {
            refreshTimeline()
        }
    }

    // =====================
    // DATA PROCESSING
    // =====================

    /**
     * Backfills missing segment cityIds from the plan at the same index
     * (plans are parallel-indexed with segments; coordinate matching would
     * collide for close-by destinations).
     */
    private fun populateCitiesInSegments(timeline: Timeline) {
        val segments = timeline.tripProfile?.segments ?: return
        val plans = timeline.plans ?: return
        segments.forEachIndexed { index, segment ->
            if ((segment.cityId ?: 0) > 0) return@forEachIndexed
            val planCityId = plans.getOrNull(index)?.city?.id ?: return@forEachIndexed
            if (planCityId > 0) {
                segment.cityId = planCityId
            }
        }
    }

    /**
     * Light-weight UI refresh for in-place timeline mutations (e.g. the
     * TimelineDate optimistic update). Re-publishes the LiveData, recomputes
     * available days, clamps the selected index, and re-renders display items
     * without re-running sync or the availability sweep.
     */
    private fun republishCurrentTimeline() {
        val timeline = _timeline.value ?: return
        _timeline.value = timeline

        val days = calculateAvailableDays(timeline)
        _availableDays.value = days

        if (days.isNotEmpty()) {
            val currentIndex = _selectedDayIndex.value ?: 0
            if (currentIndex >= days.size) {
                _selectedDayIndex.value = 0
            }
        }

        updateDisplayItems()

        updateSavedPlansCount()
    }

    /**
     * Publishes a timeline snapshot to the UI: backfills segment cityIds, recomputes
     * cities/days/display items, and restarts the availability sweep. Onboarding is
     * dispatched once, posted to the next looper cycle so the rendered timeline
     * commits before the bottom sheet appears.
     */
    private fun processTimeline(timeline: Timeline) {
        populateCitiesInSegments(timeline)
        applyCachedAvailabilityPrices(timeline)

        _timeline.value = timeline

        updateSavedPlansCount(timeline)

        timeline.tripHash.let { hash ->
            if (hash.isNotEmpty()) {
                logTimelineLoaded(timeline)
                TRPCore.notifyTimelineLoaded(hash)
            }
        }

        val uniqueCities = extractCities(timeline)
        _cities.value = uniqueCities
        com.tripian.trpcore.util.CityTimeZones.register(uniqueCities)

        val days = calculateAvailableDays(timeline)
        _availableDays.value = days

        if (days.isNotEmpty()) {
            if (!initialDayAutoSelected) {
                val todayIndex = days.indexOfFirst { CityTimeZones.isDayToday(it, timeZoneIdForDay(it)) }
                _selectedDayIndex.value = if (todayIndex >= 0) todayIndex else 0
                initialDayAutoSelected = true
            } else {
                val currentIndex = _selectedDayIndex.value ?: 0
                if (currentIndex >= days.size) {
                    _selectedDayIndex.value = 0
                }
            }
        }

        updateDisplayItems()

        if (!onboardingDispatched) {
            onboardingDispatched = true
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                checkAndShowOnboarding()
            }
        }

        availabilityCheckManager.reset()
        triggerAvailabilitySweep(timeline)
    }

    /** Publishes a timeline just fetched from the server; it is no longer stale. */
    private fun processFetchedTimeline(timeline: Timeline) {
        timelineStale = false
        processTimeline(timeline)
    }

    override fun onCleared() {
        syncGate.dropAll()
        availabilityCheckManager.cancel()
        super.onCleared()
    }

    /**
     * Invokes the post-load availability sweep against `/schedule-bulk` and applies
     * the resulting `isAvailabilityExpired` flags to timeline segments and itinerary
     * steps. Safe to call repeatedly — the manager guards against duplicate runs.
     */
    private fun triggerAvailabilitySweep(timeline: Timeline) {
        // Host policy: a host can disable the schedule-bulk availability sweep.
        if (!TRPCore.host.runsAvailabilitySweep()) return
        val selectedIdx = _selectedDayIndex.value ?: 0
        val selectedDate = _availableDays.value?.getOrNull(selectedIdx)
        val currency = TRPCore.core.appConfig.appCurrency
        val lang = TRPCore.core.appConfig.appLanguage

        availabilityCheckManager.runInitialAvailabilityCheck(
            timeline = timeline,
            selectedDate = selectedDate,
            currency = currency,
            lang = lang,
            listener = object :
                com.tripian.trpcore.domain.manager.AvailabilityCheckManager.ItemUpdateListener {
                override fun onItemUpdated(
                    segmentIndex: Int,
                    stepId: Int?,
                    isExpired: Boolean,
                    price: Double?
                ) {
                    val tl = _timeline.value ?: return
                    val segment = tl.tripProfile?.segments?.getOrNull(segmentIndex) ?: return
                    if (stepId == null) {
                        segment.additionalData?.isAvailabilityExpired = isExpired
                        segment.additionalData?.applyScheduledPrice(price, currency)
                    } else {
                        val step = tl.plans?.getOrNull(segmentIndex)?.steps
                            ?.firstOrNull { it.id == stepId }
                        step?.isAvailabilityExpired = isExpired
                        step?.poi?.applyScheduledPrice(price, currency)
                    }
                }

                override fun onDayCompleted() {
                    updateDisplayItems()
                }
            },
            onCompleted = {
                updateDisplayItems()
            }
        )
    }

    /**
     * Re-renders the timeline in the language that just became active: cards read
     * their labels at bind time, so re-publishing the model is enough.
     */
    fun onLanguageApplied() {
        if (_timeline.value == null) return
        republishCurrentTimeline()
    }

    /**
     * Re-applies prices an earlier sweep resolved, so a freshly fetched timeline
     * does not surface the price stored on the segment while the next sweep runs.
     */
    private fun applyCachedAvailabilityPrices(timeline: Timeline) {
        val currency = TRPCore.core.appConfig.appCurrency
        availabilityCheckManager.applyCachedPrices(timeline) { segmentIndex, stepId, price, cached ->
            val segment = timeline.tripProfile?.segments?.getOrNull(segmentIndex)
            if (stepId == null) {
                segment?.additionalData?.applyScheduledPrice(price, cached ?: currency)
            } else {
                timeline.plans?.getOrNull(segmentIndex)?.steps
                    ?.firstOrNull { it.id == stepId }
                    ?.poi
                    ?.applyScheduledPrice(price, cached ?: currency)
            }
        }
    }

    /**
     * Extracts cities from the timeline, preferring cached City models for complete
     * data. destinationItems (SDK input) take priority, then timeline cities,
     * deduplicated by id. Host-provided cityIds are unreliable; resolution uses
     * coordinates and names only.
     */
    private fun extractCities(timeline: Timeline): List<City> {
        val cities = mutableListOf<City>()
        val addedCityIds = mutableSetOf<Int>()

        itinerary?.destinationItems?.forEach { item ->
            val city = item.getCoordinateObject()?.let { coord ->
                tripRepository.findCityByCoordinate(coord.lat, coord.lng)
            } ?: tripRepository.findCityByName(item.title, item.countryName)

            if (city != null && !addedCityIds.contains(city.id)) {
                city.name = item.title
                cities.add(city)
                addedCityIds.add(city.id)
            }
        }

        val cityIds = mutableSetOf<Int>()
        val cityNames = mutableSetOf<String>()

        timeline.plans?.forEach { plan ->
            plan.city?.id?.let { if (it != 0) cityIds.add(it) }
            plan.city?.name?.let { cityNames.add(it) }
        }

        timeline.city?.id?.let { if (it != 0) cityIds.add(it) }
        timeline.city?.name?.let { cityNames.add(it) }

        timeline.tripProfile?.segments?.forEach { segment ->
            segment.cityId?.let { if (it != 0) cityIds.add(it) }
        }

        cityIds.forEach { cityId ->
            if (!addedCityIds.contains(cityId)) {
                val cachedCity = tripRepository.getCachedCityById(cityId)
                if (cachedCity != null) {
                    cities.add(cachedCity)
                    addedCityIds.add(cachedCity.id)
                } else {
                    val timelineCity = timeline.plans?.find { it.city?.id == cityId }?.city
                        ?: if (timeline.city?.id == cityId) timeline.city else null
                    timelineCity?.let {
                        cities.add(it)
                        addedCityIds.add(it.id)
                    }
                }
            }
        }

        if (cities.isEmpty() || cities.all { it.id == 0 }) {
            cityNames.forEach { name ->
                val cachedCity = tripRepository.findCityByName(name)
                if (cachedCity != null && !addedCityIds.contains(cachedCity.id)) {
                    cities.add(cachedCity)
                    addedCityIds.add(cachedCity.id)
                }
            }
        }

        return cities
    }

    /**
     * Computes the trip's day range. The host-supplied itinerary range is the
     * primary source (the server's TimelineDate segment can lag behind it while
     * the background date-range sync is still in flight); falls back to the
     * TimelineDate sentinel segment, then to a min/max scan of all segments.
     */
    private fun calculateAvailableDays(timeline: Timeline): List<Date> {
        itinerary?.buildTimelineDateSegment()?.let { hostRange ->
            val start = hostRange.startDate?.toDate()
            val end = hostRange.endDate?.toDate()
            if (start != null && end != null) {
                return generateDateRange(start, end)
            }
        }

        val segments = timeline.tripProfile?.segments ?: return emptyList()

        segments.firstOrNull { it.title == "TimelineDate" && !it.available }
            ?.let { sentinel ->
                val start = sentinel.startDate?.toDate()
                val end = sentinel.endDate?.toDate()
                if (start != null && end != null) {
                    return generateDateRange(start, end)
                }
            }

        var minDate: Date? = null
        var maxDate: Date? = null

        segments.forEach { segment ->
            segment.startDate?.toDate()?.let { date ->
                if (minDate == null || date.before(minDate)) minDate = date
            }
            segment.endDate?.toDate()?.let { date ->
                if (maxDate == null || date.after(maxDate)) maxDate = date
            }
        }

        return generateDateRange(minDate, maxDate)
    }

    // =====================
    // DAY FILTERING
    // =====================

    fun selectDay(index: Int) {
        if (_selectedDayIndex.value != index) {
            TRPAnalytics.log(
                TRPAnalyticsEvent.TIMELINE_DAY_CHANGED,
                mapOf(TRPAnalyticsParam.TRIP_HASH to _tripHash, TRPAnalyticsParam.DAY_INDEX to index)
            )
        }
        _selectedDayIndex.value = index
        selectedStepId = null
        collapsedSectionCityIds.clear()
        updateDisplayItems()
    }

    /**
     * Rebuilds display items for the selected day, preserving expand states and
     * cached route info so async refreshes don't wipe them off the UI.
     */
    private fun updateDisplayItems() {
        val items = publishDisplayItems() ?: return

        if (usesFlatTimeline) {
            requestMissingFlatRoutes(items)
            reportPlanGeneratedWithoutPois()
        }

        updateMapSteps()
    }

    /** The selected day's list as built, with the conflicting item ids of its band when one is shown. */
    private class DayDisplay(
        val items: List<TimelineDisplayItem>,
        val dayKey: String,
        val bandConflictIds: Set<String>?
    )

    /**
     * Builds and publishes the selected day's list, recording whether the screen has to
     * scroll its conflict band into view. Returns the published items.
     */
    private fun publishDisplayItems(): List<TimelineDisplayItem>? {
        val display = buildDisplayItems() ?: return null
        conflictBandReveal.onPublished(display.dayKey, display.bandConflictIds)
        _displayItems.value = display.items
        return display.items
    }

    /**
     * One-shot: true when the list just published starts with a conflict band that has to be
     * scrolled into view once the list is committed: the band just appeared, the day changed,
     * or an item that was not conflicting started to conflict. Retimed or resolved conflicts
     * do not trigger it.
     */
    fun consumeConflictBandReveal(): Boolean = conflictBandReveal.consume()

    /**
     * Builds the selected day's display items, carrying over the Recommendations
     * expand state and cached route info, with the conflict banner prepended when due.
     * Null when the timeline or the selected day is not available.
     */
    private fun buildDisplayItems(): DayDisplay? {
        val timeline = _timeline.value ?: return null
        val days = _availableDays.value ?: return null
        val selectedIndex = _selectedDayIndex.value ?: 0

        if (selectedIndex >= days.size) return null

        val existingExpandStates = _displayItems.value
            ?.filterIsInstance<TimelineDisplayItem.Recommendations>()
            ?.associate { it.plan.id to it.isExpanded }
            ?: emptyMap()

        val selectedDate = days[selectedIndex]
        val items = displayItemBuilder.build(
            timeline = timeline,
            date = selectedDate,
            cities = _cities.value ?: emptyList(),
            collapsedSectionCityIds = collapsedSectionCityIds,
            emptyStateMessage = getLanguageForKey(LanguageConst.NO_PLANS_YET),
            hiddenSegmentIndices = pendingDeletionSegmentIndices,
            flatRoutes = flatRouteCache
        )

        val itemsWithPreservedState = items.map { item ->
            if (item is TimelineDisplayItem.Recommendations) {
                val savedExpanded = existingExpandStates[item.plan.id]
                val cachedRoutes = item.segmentIndex?.let { _routeInfoCache[it] }
                item.copy(
                    isExpanded = savedExpanded ?: item.isExpanded,
                    routeInfoList = if (!cachedRoutes.isNullOrEmpty()) cachedRoutes else item.routeInfoList
                )
            } else {
                item
            }
        }

        return injectConflictBannerIfNeeded(itemsWithPreservedState, timeline, selectedDate)
    }

    /**
     * Prepends a [TimelineDisplayItem.ConflictWarning] when any item of the day conflicts,
     * collapsed city sections included, unless the user dismissed the banner while every
     * currently conflicting item was already conflicting.
     */
    private fun injectConflictBannerIfNeeded(
        items: List<TimelineDisplayItem>,
        timeline: Timeline,
        date: Date
    ): DayDisplay {
        val dayKey = date.toApiDateString()
        val conflictIds = dayConflictIds(timeline, date)
        if (!conflictBannerDismissals.shouldShow(dayKey, conflictIds)) {
            return DayDisplay(items, dayKey, bandConflictIds = null)
        }
        return DayDisplay(listOf(TimelineDisplayItem.ConflictWarning) + items, dayKey, conflictIds)
    }

    /** Ids of every conflicting item on [date], whether or not its city section is collapsed. */
    private fun dayConflictIds(timeline: Timeline, date: Date): Set<String> =
        ConflictBannerDismissals.conflictIdsOf(
            displayItemBuilder.conflictStampedItems(
                timeline = timeline,
                date = date,
                cities = _cities.value ?: emptyList(),
                hiddenSegmentIndices = pendingDeletionSegmentIndices
            )
        )

    /**
     * Dismisses the conflict banner for the selected day's currently conflicting items; it
     * returns on that day only when another item starts to conflict, and other days are
     * unaffected.
     */
    fun dismissConflictBanner() {
        val timeline = _timeline.value
        val date = _availableDays.value?.getOrNull(_selectedDayIndex.value ?: 0)
        if (timeline != null && date != null) {
            conflictBannerDismissals.dismiss(date.toApiDateString(), dayConflictIds(timeline, date))
        }
        updateDisplayItems()
    }

    /**
     * City IDs whose section is currently collapsed in the Timeline list. When a
     * city is in this set, [TimelineDisplayItemBuilder] emits only the header +
     * footer for that group (its actual content items are filtered out). Reset
     * on day change and on full timeline refresh.
     */
    private val collapsedSectionCityIds: MutableSet<Int> = mutableSetOf()

    fun isSectionCollapsed(cityId: Int): Boolean = cityId in collapsedSectionCityIds

    fun toggleSectionCollapsed(cityId: Int) {
        if (cityId == 0) return
        if (cityId in collapsedSectionCityIds) {
            collapsedSectionCityIds.remove(cityId)
        } else {
            collapsedSectionCityIds.add(cityId)
        }
        updateDisplayItems()
    }

    /**
     * Flips the expanded/collapsed state of the Recommendations cell for [planId].
     * State is written back into `_displayItems` so [updateDisplayItems]'
     * preservation pass keeps the choice across full refreshes.
     */
    fun toggleRecommendationExpanded(planId: String) {
        val current = _displayItems.value ?: return
        val updated = current.map { item ->
            if (item is TimelineDisplayItem.Recommendations && item.plan.id == planId) {
                item.copy(isExpanded = !item.isExpanded)
            } else {
                item
            }
        }
        _displayItems.value = updated
    }

    // =====================
    // SMART RECOMMENDATIONS
    // =====================

    /**
     * "yyyy-MM-dd" → the activity ids that day already holds, in API form. Handed to
     * the AddPlan flow, which blocks days already holding the picked activity and
     * sends the chosen day's ids as `excludedActivityIds`.
     */
    fun plannedActivityIdsByDay(): Map<String, List<String>> =
        _timeline.value?.plannedActivityIdsByDay() ?: emptyMap()

    /** "yyyy-MM-dd" → POI ids that day already holds; the add-place flow blocks repeats. */
    fun plannedPoiIdsByDay(): Map<String, List<String>> =
        _timeline.value?.plannedPoiIdsByDay() ?: emptyMap()

    /**
     * "yyyy-MM-dd" → the timed plans of each trip day that take part in conflict
     * detection; the AddPlan flow checks a new plan's time against them.
     */
    fun plannedTimeSlotsByDay(): Map<String, List<PlannedTimeSlot>> {
        val timeline = _timeline.value ?: return emptyMap()
        val cities = _cities.value.orEmpty()
        return _availableDays.value.orEmpty()
            .associate { day ->
                day.toApiDateString() to displayItemBuilder.plannedTimeSlots(
                    timeline = timeline,
                    date = day,
                    cities = cities,
                    hiddenSegmentIndices = pendingDeletionSegmentIndices
                )
            }
            .filterValues { it.isNotEmpty() }
    }

    /**
     * Activity ids the engine must not suggest for [dayKey]: booked/reserved activities
     * anywhere in the trip, plus activity steps already planned on that day.
     *
     * @param dayKey "yyyy-MM-dd" of the day the new segment covers.
     * @param cityId fallback city for planned activities that carry none.
     */
    /**
     * Exclusions that hold for every day of the trip: activities already booked or
     * reserved anywhere in it, plus favorites the user removed from the timeline.
     * The AddPlan flow adds the chosen day's own ids on top of these.
     */
    /** Trip window as "yyyy-MM-dd"; POI detail scopes its product query to it. */
    fun tripDateRange(): Pair<String?, String?> {
        val days = _availableDays.value.orEmpty()
        return days.firstOrNull()?.toApiDateString() to days.lastOrNull()?.toApiDateString()
    }

    fun tripWideExcludedActivityIds(): List<String> {
        val bookings = _timeline.value
            ?.plannedActivities()
            ?.filter { it.source == PlannedActivitySource.BOOKING }
            ?.map { ActivityIdFormat.make(it.productId, it.providerId, it.cityId) }
            .orEmpty()

        val removedFavorites = com.tripian.trpcore.util.RemovedFavoritesStore
            .removedBaseIds(preferences, _tripHash)
            .map { ActivityIdFormat.make(it) }

        return (bookings + removedFavorites)
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun collectExcludedActivityIds(dayKey: String, cityId: Int): List<String> {
        val planned = _timeline.value
            ?.plannedActivities()
            ?.filter { it.source == PlannedActivitySource.BOOKING || it.day == dayKey }
            ?.map { ActivityIdFormat.make(it.productId, it.providerId, it.cityId ?: cityId) }
            .orEmpty()

        val userExcluded = DeletedActivitiesStore.excludedEntries(
            com.tripian.trpcore.util.RemovedFavoritesStore.removedBaseIds(preferences, _tripHash),
            DeletedActivitiesStore.deletedEntries(preferences, _tripHash)
        ).map { entry ->
            ActivityIdFormat.make(
                entry,
                DeletedActivitiesStore.providerIdOf(entry) ?: ActivityIdFormat.DEFAULT_PROVIDER_ID,
                cityId
            )
        }

        return (planned + userExcluded)
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun createSmartRecommendationSegment(data: AddPlanData) {
        val city = data.selectedCity
        val selectedDate = data.selectedDate

        if (city == null || selectedDate == null) {
            return
        }

        val validCity = if (city.id == 0 && city.name != null) {
            tripRepository.findCityByName(city.name!!) ?: city
        } else {
            city
        }

        if (validCity.id == 0) {
            _error.value = getLanguageForKey(com.tripian.trpcore.util.LanguageConst.COMMON_ERROR)
            return
        }

        val startTime = data.startTime ?: "10:00"
        val endTime = data.endTime ?: "18:00"
        if (AddPlanTimeRules.isStartInPast(selectedDate, startTime, CityTimeZones.nowInCity(validCity))) {
            _smartCreateError.value = TimePickerHints.pastTimesUnavailableText()
            return
        }

        if (writesRunImmediately) {
            existingPlanIds = currentPlanIds()
            _smartCreateInProgress.value = true
            val request = smartSegmentRequest(validCity, selectedDate, startTime, endTime)
            viewModelScope.launch { performSmartSegmentCreate(data, validCity, request) }
            return
        }

        _smartCreateInProgress.value = true
        launchGatedWrite(
            onRefreshFailed = { error ->
                _smartCreateInProgress.value = false
                _smartCreateError.value = userErrorText(error)
            }
        ) {
            existingPlanIds = currentPlanIds()
            val request = smartSegmentRequest(validCity, selectedDate, startTime, endTime)
            performSmartSegmentCreate(data, validCity, request)
        }
    }

    /**
     * Runs [action] through [syncGate]. While the timeline is stale it is re-fetched silently
     * first; when that fetch fails, [action] does not run and [onRefreshFailed] closes the
     * write and shows its error. The timeline then stays stale.
     */
    private fun launchGatedWrite(onRefreshFailed: (Throwable) -> Unit, action: suspend () -> Unit) {
        viewModelScope.launch {
            syncGate.runWhenOpen {
                val refreshError = refreshIfStale()
                if (refreshError == null) action() else onRefreshFailed(refreshError)
            }
        }
    }

    /** @return null when the timeline is current, otherwise why the stale timeline could not be re-fetched. */
    private suspend fun refreshIfStale(): Throwable? {
        if (!timelineStale) return null
        val result = runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash)) }
        currentCoroutineContext().ensureActive()
        val fresh = result.getOrElse { return it }
        clearRouteInfoCache()
        applySilentRefresh(fresh)
        return null
    }

    private fun userErrorText(error: Throwable): String =
        getLanguageForKey(ApiErrorMapper.userMessageKey(error))

    /** Publishes a silently fetched timeline and drops the segments hidden for background deletion. */
    private fun applySilentRefresh(fresh: Timeline) {
        pendingDeletionSegmentIndices = emptySet()
        processFetchedTimeline(fresh)
    }

    /** Title, window and exclusions of a smart segment, read from the timeline at send time. */
    private class SmartSegmentRequest(
        val title: String,
        val startDate: String,
        val endDate: String,
        val excludedActivityIds: List<String>
    )

    private fun currentPlanIds(): Set<String> =
        _timeline.value?.plans
            ?.map { it.id }
            ?.filter { it.isNotEmpty() }
            ?.toSet() ?: emptySet()

    private fun smartSegmentRequest(
        city: City,
        selectedDate: Date,
        startTime: String,
        endTime: String
    ): SmartSegmentRequest {
        val dateStr = selectedDate.toApiDateString()
        return SmartSegmentRequest(
            title = generateSegmentTitle(city, selectedDate),
            startDate = "$dateStr $startTime",
            endDate = "$dateStr $endTime",
            excludedActivityIds = collectExcludedActivityIds(dateStr, city.id)
        )
    }

    private suspend fun performSmartSegmentCreate(
        data: AddPlanData,
        validCity: City,
        request: SmartSegmentRequest
    ) {
        runCatching {
            createSegmentUseCase(
                CreateSegmentUseCase.Params(
                    tripHash = _tripHash,
                    title = request.title,
                    cityId = validCity.id,
                    startDate = request.startDate,
                    endDate = request.endDate,
                    adults = data.travelers,
                    children = 0,
                    activityFreeText = data.smartCategoriesAsString,
                    excludedActivityIds = request.excludedActivityIds,
                    smartRecommendation = true,
                    accommodation = data.startingPointAccommodation
                )
            )
        }
            .onSuccess {
                TRPAnalytics.log(
                    TRPAnalyticsEvent.STEP_ADDED,
                    mapOf(
                        TRPAnalyticsParam.SOURCE to TRPAnalyticsScreen.ADD_PLAN,
                        TRPAnalyticsParam.TRIP_HASH to _tripHash,
                        TRPAnalyticsParam.DAY_INDEX to data.selectedDayIndex,
                        TRPAnalyticsParam.ITEM_TYPE to TRPAnalyticsItemType.SMART_RECOMMENDATION,
                        TRPAnalyticsParam.CATEGORIES to data.selectedCategories,
                        TRPAnalyticsParam.CITY_ID to validCity.id,
                        TRPAnalyticsParam.TIME to "${data.startTime}-${data.endTime}"
                    )
                )
                _smartCreateInProgress.value = false
                _smartSegmentCreated.value = data.selectedDayIndex
                showLottieLoading()
                waitForSegmentGeneration()
            }
            .onFailure {
                _smartCreateInProgress.value = false
                _smartCreateError.value = getLanguageForKey(ApiErrorMapper.userMessageKey(it))
            }
    }

    private fun waitForSegmentGeneration() {
        viewModelScope.launch {
            runCatching { waitForGenerationUseCase(WaitForGenerationUseCase.Params(_tripHash)) }
                .onSuccess { timeline ->
                    val newPlanId = try {
                        timeline.plans?.find { plan ->
                            plan.id.isNotEmpty() && plan.id !in existingPlanIds
                        }?.id
                    } catch (e: Exception) {
                        null
                    }
                    conflictBandReveal.withForcedReveal { processTimeline(timeline) }
                    val bandShown = _displayItems.value?.firstOrNull() is TimelineDisplayItem.ConflictWarning
                    if (!newPlanId.isNullOrEmpty() && !bandShown) {
                        _scrollToNewSegmentPlanId.value = newPlanId
                    }
                    hideLottieLoading()
                }
                .onFailure {
                    hideLottieLoading()
                    refreshTimeline()
                }
        }
    }

    private fun generateSegmentTitle(city: City, date: Date): String {
        val baseTitle = getLanguageForKey(LanguageConst.RECOMMENDATIONS)
        val dateStr = date.toApiDateString()

        val existingCount = _timeline.value?.tripProfile?.segments
            ?.filter { segment ->
                (segment.segmentType == SegmentType.ITINERARY || segment.segmentType == "itinerary") &&
                        segment.startDate?.startsWith(dateStr) == true &&
                        segment.cityId == city.id &&
                        segment.title?.startsWith(baseTitle) == true
            }
            ?.size ?: 0

        return if (existingCount == 0) {
            baseTitle
        } else {
            "$baseTitle ${existingCount + 1}"
        }
    }

    // =====================
    // DELETE OPERATIONS
    // =====================

    fun deleteSegment(segmentIndex: Int) {
        showBottomSheetLoader(LanguageConst.LOADING_TEXT_REMOVING_FROM_PLAN, "Removing from plan")
        if (writesRunImmediately) {
            viewModelScope.launch { performDeleteSegment(segmentIndex) }
            return
        }

        val key = segmentKeyAt(segmentIndex)
        launchGatedWrite(
            onRefreshFailed = { error ->
                hideLottieLoading()
                _error.value = userErrorText(error)
            }
        ) {
            val currentIndex = key?.locateIn(_timeline.value?.tripProfile?.segments)
            if (currentIndex == null) {
                hideLottieLoading()
            } else {
                performDeleteSegment(currentIndex)
            }
        }
    }

    private fun segmentKeyAt(segmentIndex: Int): TimelineSegmentKey? =
        _timeline.value?.tripProfile?.segments?.getOrNull(segmentIndex)?.let(TimelineSegmentKey::of)

    private fun stepExists(stepId: Int): Boolean =
        _timeline.value?.plans?.any { plan -> plan.steps?.any { it.id == stepId } == true } == true

    private suspend fun performDeleteSegment(segmentIndex: Int) {
        val removedSegment = _timeline.value?.tripProfile?.segments?.getOrNull(segmentIndex)
        val deletedActivityIds = recordableSegmentEntries(segmentIndex)

        runCatching { deleteSegmentUseCase(DeleteSegmentUseCase.Params(_tripHash, segmentIndex)) }
            .onSuccess {
                DeletedActivitiesStore.addDeleted(preferences, _tripHash, deletedActivityIds)
                removedSegment?.let { logSegmentEvent(TRPAnalyticsEvent.STEP_REMOVED, it) }
                val mutated = applyLocalSegmentDelete(segmentIndex)
                hideLottieLoading()
                showItemRemovedToast()
                if (mutated) {
                    republishCurrentTimeline()
                } else {
                    refreshTimeline()
                }
            }
            .onFailure { t ->
                _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                hideLottieLoading()
            }
    }

    /**
     * Removes the segment at [segmentIndex] from the in-memory timeline cache.
     * `plans` is parallel-indexed with `tripProfile.segments`, so the matching
     * plan is dropped too. Returns `true` when the cache actually mutated.
     */
    private fun applyLocalSegmentDelete(segmentIndex: Int): Boolean {
        val tl = _timeline.value ?: return false
        val segments = tl.tripProfile?.segments ?: return false
        val updatedSegments = TimelineCacheEdits.withoutIndex(segments, segmentIndex) ?: return false
        tl.tripProfile?.segments = updatedSegments
        tl.plans
            ?.let { plans -> TimelineCacheEdits.withoutIndex(plans, segmentIndex) }
            ?.let { tl.plans = it }
        return true
    }

    fun deleteStep(stepId: Int) {
        showBottomSheetLoader(LanguageConst.LOADING_TEXT_REMOVING_FROM_PLAN, "Removing from plan")
        if (writesRunImmediately) {
            viewModelScope.launch { performDeleteStep(stepId) }
            return
        }

        launchGatedWrite(
            onRefreshFailed = { error ->
                hideLottieLoading()
                _error.value = userErrorText(error)
            }
        ) {
            if (stepExists(stepId)) {
                performDeleteStep(stepId)
            } else {
                hideLottieLoading()
            }
        }
    }

    private suspend fun performDeleteStep(stepId: Int) {
        val removedStep = analyticsStepById(stepId)
        val deletedActivityIds = recordableStepEntries(stepId)

        runCatching { deleteStepUseCase(DeleteStepUseCase.Params(stepId)) }
            .onSuccess {
                DeletedActivitiesStore.addDeleted(preferences, _tripHash, deletedActivityIds)
                removedStep?.let { logStepEvent(TRPAnalyticsEvent.STEP_REMOVED, it) }
                val mutated = applyLocalStepDelete(stepId)
                hideLottieLoading()
                showItemRemovedToast()
                if (mutated) {
                    republishCurrentTimeline()
                } else {
                    refreshTimeline()
                }
            }
            .onFailure { t ->
                _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(t))
                hideLottieLoading()
            }
    }

    /**
     * Store entries for the activities the user deletes with the segment at [segmentIndex]:
     * the user-added activity of a reserved segment (default provider) and its plan's activity steps.
     */
    private fun recordableSegmentEntries(segmentIndex: Int): Set<String> {
        val tl = _timeline.value ?: return emptySet()
        val segment = tl.tripProfile?.segments?.getOrNull(segmentIndex) ?: return emptySet()
        val userAddedActivity = segment.additionalData?.activityId
            ?.takeIf { segment.segmentType == SegmentType.RESERVED_ACTIVITY }
            ?.let { DeletedActivitiesStore.Candidate(it) }
        val candidates = listOfNotNull(userAddedActivity) +
            tl.planFor(segment)?.steps.orEmpty().mapNotNull { it.deletedActivityCandidate() }
        return DeletedActivitiesStore.recordableEntries(segment.segmentType, candidates, bookedMatchKeys(tl))
    }

    /** Store entry for the activity the user deletes with the step [stepId]; none for places and host bookings. */
    private fun recordableStepEntries(stepId: Int): Set<String> {
        val tl = _timeline.value ?: return emptySet()
        val plan = tl.plans?.firstOrNull { plan -> plan.steps?.any { it.id == stepId } == true }
            ?: return emptySet()
        val step = plan.steps?.firstOrNull { it.id == stepId } ?: return emptySet()
        val segmentType = tl.tripProfile?.segments
            ?.firstOrNull { tl.planFor(it)?.id == plan.id }
            ?.segmentType
        return DeletedActivitiesStore.recordableEntries(
            segmentType,
            listOfNotNull(step.deletedActivityCandidate()),
            bookedMatchKeys(tl)
        )
    }

    private fun com.tripian.one.api.timeline.model.TimelineStep.deletedActivityCandidate(): DeletedActivitiesStore.Candidate? {
        if (stepType != STEP_TYPE_ACTIVITY) return null
        val additionalData = poi?.additionalData ?: return null
        return DeletedActivitiesStore.Candidate(additionalData.productId, additionalData.providerId)
    }

    /** Match keys of the host bookings ("booked_activity" segments) in [timeline]. */
    private fun bookedMatchKeys(timeline: Timeline): Set<String> =
        timeline.tripProfile?.segments.orEmpty()
            .filter { it.segmentType == SegmentType.BOOKED_ACTIVITY }
            .mapNotNull { ActivityIdFormat.matchKey(it.additionalData?.activityId) }
            .toSet()

    private fun showItemRemovedToast() {
        val key = LanguageConst.ADD_PLAN_TOAST_ITEM_REMOVED
        val message = getLanguageForKey(key)
            .let { if (it.isBlank() || it == key) ITEM_REMOVED_FALLBACK else it }
        showAlert(AlertType.SUCCESS, message)
    }

    /**
     * Removes the step with [stepId] from the in-memory timeline cache.
     * Returns `true` if the cached structure actually changed — callers use
     * this to decide between a cheap republish and a full refetch.
     */
    private fun applyLocalStepDelete(stepId: Int): Boolean {
        val tl = _timeline.value ?: return false
        var removedSomewhere = false
        tl.plans?.forEach { plan ->
            val current = plan.steps ?: return@forEach
            TimelineCacheEdits.withoutMatching(current) { it.id == stepId }?.let { updated ->
                plan.steps = updated
                removedSomewhere = true
            }
        }
        return removedSomewhere
    }

    /**
     * Delete a step using the TimelineStep object
     */
    fun deleteStep(step: com.tripian.one.api.timeline.model.TimelineStep) {
        deleteStep(step.id)
    }

    /**
     * Update step time
     * @param stepId The step ID to update
     * @param startTime New start time in HH:mm format
     * @param endTime New end time in HH:mm format; null keeps the step's known duration from the
     * new start (clamped to 23:59 of the same day), or stores end = start when its duration is unknown
     */
    fun updateStepTime(
        stepId: Int,
        startTime: String?,
        endTime: String?,
        // See [updateSegmentTime]'s useInlineLoader.
        useInlineLoader: Boolean = false,
        // Direct result callback for callers that own their own sheet instance
        // (e.g. a plain TimeSelectionBottomSheet local val) instead of routing
        // through the shared [changeTimeFinished] LiveData.
        onInlineResult: ((success: Boolean) -> Unit)? = null
    ) {
        if (startTime == null && endTime == null) return

        if (!useInlineLoader) {
            showBottomSheetLoader(LanguageConst.LOADING_TEXT_CHANGING_TIME, "Changing time")
        }

        if (writesRunImmediately) {
            val resolvedEndTime = endTime ?: startTime?.let { stepEndTimeFor(stepId, it) }
            viewModelScope.launch {
                performStepTimeUpdate(stepId, startTime, resolvedEndTime, useInlineLoader, onInlineResult)
            }
            return
        }

        launchGatedWrite(
            onRefreshFailed = { error -> failTimeChange(useInlineLoader, onInlineResult, error) }
        ) {
            if (stepExists(stepId)) {
                val resolvedEndTime = endTime ?: startTime?.let { stepEndTimeFor(stepId, it) }
                performStepTimeUpdate(stepId, startTime, resolvedEndTime, useInlineLoader, onInlineResult)
            } else {
                dropTimeChange(useInlineLoader, onInlineResult)
            }
        }
    }

    /** Closes a waiting time change whose target disappeared during the sync, without an error. */
    private fun dropTimeChange(useInlineLoader: Boolean, onInlineResult: ((success: Boolean) -> Unit)?) {
        if (useInlineLoader) _changeTimeFinished.value = false else hideLottieLoading()
        onInlineResult?.invoke(false)
    }

    /** Closes a time change that could not be sent and shows [error] to the user. */
    private fun failTimeChange(
        useInlineLoader: Boolean,
        onInlineResult: ((success: Boolean) -> Unit)?,
        error: Throwable
    ) {
        if (!useInlineLoader) hideLottieLoading()
        _error.value = userErrorText(error)
        if (useInlineLoader) _changeTimeFinished.value = false
        onInlineResult?.invoke(false)
    }

    private suspend fun performStepTimeUpdate(
        stepId: Int,
        startTime: String?,
        resolvedEndTime: String?,
        useInlineLoader: Boolean,
        onInlineResult: ((success: Boolean) -> Unit)?
    ) {
        var widenedSegment: WidenedSegment? = null
        runCatching {
            widenedSegment = widenSegmentToFitStep(stepId, startTime, resolvedEndTime)
            updateStepTimeUseCase(
                UpdateStepTimeUseCase.Params(
                    stepId = stepId,
                    startTime = startTime,
                    endTime = resolvedEndTime
                )
            )
        }
            .onSuccess {
                analyticsStepById(stepId)?.let {
                    logStepEvent(
                        TRPAnalyticsEvent.STEP_TIME_CHANGED,
                        it,
                        mapOf(TRPAnalyticsParam.TIME to "$startTime-$resolvedEndTime")
                    )
                }
                reloadTimelineAndFinishTimeChange(useInlineLoader) {
                    val stepUpdated = applyLocalStepTimeUpdate(stepId, startTime, resolvedEndTime)
                    val segmentWidened = widenedSegment?.let(::applyLocalSegmentRange) ?: false
                    stepUpdated || segmentWidened
                }
                onInlineResult?.invoke(true)
            }
            .onFailure {
                widenedSegment?.let { refetchTimelineAfterPartialTimeChange(it) }
                if (!useInlineLoader) hideLottieLoading()
                _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(it))
                if (useInlineLoader) _changeTimeFinished.value = false
                onInlineResult?.invoke(false)
            }
    }

    /** A segment whose window was widened on the backend to fit a moved step. */
    private data class WidenedSegment(val segmentIndex: Int, val range: SegmentTimeRange)

    /**
     * Re-fetches the timeline after [widened] was accepted but the step update failed, so the
     * client reflects the widened segment. A fetch failure applies [widened] locally instead.
     */
    private suspend fun refetchTimelineAfterPartialTimeChange(widened: WidenedSegment) {
        clearRouteInfoCache()
        runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash)) }
            .onSuccess { timeline -> processFetchedTimeline(timeline) }
            .onFailure { if (applyLocalSegmentRange(widened)) republishCurrentTimeline() }
    }

    /** Writes [widened]'s window onto the local segment; `false` when the segment is gone. */
    private fun applyLocalSegmentRange(widened: WidenedSegment): Boolean {
        val segment = _timeline.value?.tripProfile?.segments?.getOrNull(widened.segmentIndex)
            ?: return false
        segment.startDate = widened.range.startDate
        segment.endDate = widened.range.endDate
        segment.additionalData?.let { add ->
            add.startDatetime = widened.range.startDate
            add.endDatetime = widened.range.endDate
        }
        return true
    }

    /**
     * Widens the segment that owns [stepId] when the step's new window falls outside the
     * segment's startDate..endDate, since the step endpoint rejects such a move. A point
     * segment holding only this step moves with a point step instead of widening. Booked and
     * reserved segments are left untouched so their booking times are never rewritten.
     * Throws when the segment update fails so the step update is never sent.
     *
     * @return the widened segment once the backend accepted it, `null` when no widening was needed
     */
    private suspend fun widenSegmentToFitStep(stepId: Int, startTime: String?, endTime: String?): WidenedSegment? {
        val timeline = _timeline.value ?: return null
        val plans = timeline.plans ?: return null
        val segmentIndex = plans.indexOfFirst { plan -> plan.steps?.any { it.id == stepId } == true }
        if (segmentIndex < 0) return null
        val plan = plans[segmentIndex]
        val segment = timeline.tripProfile?.segments?.getOrNull(segmentIndex) ?: return null
        if (segment.segmentType !in WIDENABLE_SEGMENT_TYPES) return null
        val step = plan.steps?.firstOrNull { it.id == stepId } ?: return null

        val stepDate = SegmentTimeRangeAdjustment.datePartOf(step.startDateTimes)
            ?: SegmentTimeRangeAdjustment.datePartOf(plan.startDate)
            ?: SegmentTimeRangeAdjustment.datePartOf(segment.startDate)
            ?: return null
        val stepStartTime = startTime ?: SegmentTimeRangeAdjustment.timePartOf(step.startDateTimes) ?: return null
        val stepWindow = SegmentTimeRangeAdjustment.stepWindow(stepDate, stepStartTime, endTime) ?: return null
        val widened = SegmentTimeRangeAdjustment.fittedRange(
            segmentStart = segment.startDate,
            segmentEnd = segment.endDate,
            stepStart = stepWindow.startDate,
            stepEnd = stepWindow.endDate,
            segmentHoldsOnlyThisStep = plan.steps?.size == 1
        ) ?: return null

        val newStartTime = SegmentTimeRangeAdjustment.timePartOf(widened.startDate) ?: return null
        val newEndTime = SegmentTimeRangeAdjustment.timePartOf(widened.endDate) ?: return null
        updateSegmentTimeUseCase(
            UpdateSegmentTimeUseCase.Params(
                tripHash = _tripHash,
                segmentIndex = segmentIndex,
                original = segment,
                newStartTime = newStartTime,
                newEndTime = newEndTime,
                newDate = SegmentTimeRangeAdjustment.datePartOf(widened.startDate),
                newEndDate = SegmentTimeRangeAdjustment.datePartOf(widened.endDate)
            )
        )
        return WidenedSegment(segmentIndex, widened)
    }

    /** "HH:mm" end for [stepId] moved to [newStartTime] with no picked end; see [TimeSpanRule.endKeepingDuration]. */
    private fun stepEndTimeFor(stepId: Int, newStartTime: String): String {
        val step = _timeline.value?.plans
            ?.firstNotNullOfOrNull { plan -> plan.steps?.firstOrNull { it.id == stepId } }
        val minutes = TimeSpanRule.knownMinutes(step?.startDateTimes, step?.endDateTimes)
        return TimeSpanRule.endKeepingDuration(minutes, newStartTime)
    }

    private fun applyLocalStepTimeUpdate(
        stepId: Int,
        newStartTime: String?,
        newEndTime: String?
    ): Boolean {
        val tl = _timeline.value ?: return false
        tl.plans?.forEach { plan ->
            plan.steps?.firstOrNull { it.id == stepId }?.let { step ->
                availabilityCheckManager.invalidatePricesFor(step.poi?.additionalData?.productId)
                val window = localStepWindow(step, newStartTime, newEndTime)
                if (window != null) {
                    step.startDateTimes = window.startDate
                    step.endDateTimes = window.endDate
                } else {
                    newStartTime?.let { step.startDateTimes = replaceHourMinute(step.startDateTimes, it) }
                    newEndTime?.let { step.endDateTimes = replaceHourMinute(step.endDateTimes, it) }
                }
                return true
            }
        }
        return false
    }

    /** The step's new start and end placed on its start day, or null when there is no new end or the step's start cannot be parsed. */
    private fun localStepWindow(
        step: com.tripian.one.api.timeline.model.TimelineStep,
        newStartTime: String?,
        newEndTime: String?
    ): SegmentTimeRange? {
        if (newEndTime == null) return null
        val date = SegmentTimeRangeAdjustment.datePartOf(step.startDateTimes) ?: return null
        val startTime = newStartTime ?: SegmentTimeRangeAdjustment.timePartOf(step.startDateTimes) ?: return null
        return SegmentTimeRangeAdjustment.stepWindow(date, startTime, newEndTime)
    }

    /**
     * Show change time picker for a step
     * This will be handled by the activity to show TimeSelectionBottomSheet
     */
    private val _showChangeTimePickerStep =
        MutableLiveData<com.tripian.one.api.timeline.model.TimelineStep?>()
    val showChangeTimePickerStep: LiveData<com.tripian.one.api.timeline.model.TimelineStep?> =
        _showChangeTimePickerStep

    fun showStepChangeTimePicker(step: com.tripian.one.api.timeline.model.TimelineStep) {
        _showChangeTimePickerStep.value = step
    }

    /**
     * Edit a top-level segment's start/end time. Times are "HH:mm". When [newDate]
     * ("yyyy-MM-dd") is provided the segment is moved to that day; otherwise the
     * segment's existing date is preserved. A null [endTime] stores the segment with
     * end = start (unknown duration).
     */
    fun updateSegmentTime(
        segment: TimelineSegment,
        segmentIndex: Int,
        startTime: String?,
        endTime: String?,
        newDate: String? = null,
        newPrice: Double? = null,
        // true when the caller (ActivityTimeSelection change-time sheet) shows an
        // inline loader inside the open sheet and dismisses it via
        // [changeTimeFinished]; the VM then skips its own bottom-sheet loader.
        useInlineLoader: Boolean = false,
        // See [updateStepTime]'s onInlineResult.
        onInlineResult: ((success: Boolean) -> Unit)? = null
    ) {
        if (startTime == null) {
            onInlineResult?.invoke(false)
            return
        }

        if (!useInlineLoader) {
            showBottomSheetLoader(LanguageConst.LOADING_TEXT_CHANGING_TIME, "Changing time")
        }

        val change = SegmentTimeChange(startTime, endTime, newDate, newPrice, useInlineLoader, onInlineResult)
        if (writesRunImmediately) {
            viewModelScope.launch { performSegmentTimeUpdate(segment, segmentIndex, change) }
            return
        }

        val key = TimelineSegmentKey.of(segment)
        launchGatedWrite(
            onRefreshFailed = { error -> failTimeChange(useInlineLoader, onInlineResult, error) }
        ) {
            val segments = _timeline.value?.tripProfile?.segments
            val currentIndex = key.locateIn(segments)
            val currentSegment = currentIndex?.let { segments?.getOrNull(it) }
            if (currentIndex == null || currentSegment == null) {
                dropTimeChange(useInlineLoader, onInlineResult)
            } else {
                performSegmentTimeUpdate(currentSegment, currentIndex, change)
            }
        }
    }

    /** The user's requested segment time change, carried unchanged while it waits for the sync. */
    private class SegmentTimeChange(
        val startTime: String,
        val endTime: String?,
        val newDate: String?,
        val newPrice: Double?,
        val useInlineLoader: Boolean,
        val onInlineResult: ((success: Boolean) -> Unit)?
    )

    private suspend fun performSegmentTimeUpdate(
        segment: TimelineSegment,
        segmentIndex: Int,
        change: SegmentTimeChange
    ) {
        runCatching {
            updateSegmentTimeUseCase(
                UpdateSegmentTimeUseCase.Params(
                    tripHash = _tripHash,
                    segmentIndex = segmentIndex,
                    original = segment,
                    newStartTime = change.startTime,
                    newEndTime = change.endTime,
                    newDate = change.newDate,
                    newPrice = change.newPrice
                )
            )
        }
            .onSuccess {
                logSegmentEvent(
                    TRPAnalyticsEvent.STEP_TIME_CHANGED,
                    segment,
                    mapOf(
                        TRPAnalyticsParam.TIME to listOfNotNull(change.startTime, change.endTime).joinToString("-"),
                        TRPAnalyticsParam.DATE to change.newDate
                    )
                )
                reloadTimelineAndFinishTimeChange(change.useInlineLoader) {
                    applyLocalSegmentTimeUpdate(
                        segmentIndex, change.startTime, change.endTime, change.newDate, change.newPrice
                    )
                }
                change.onInlineResult?.invoke(true)
            }
            .onFailure {
                if (!change.useInlineLoader) hideLottieLoading()
                _error.value = getLanguageForKey(ApiErrorMapper.userMessageKey(it))
                if (change.useInlineLoader) _changeTimeFinished.value = false
                change.onInlineResult?.invoke(false)
            }
    }

    /**
     * Shared tail of a change-time operation: re-fetches and publishes the timeline,
     * then closes the loader. On a fetch failure, falls back to the optimistic local
     * mutation. Closes the inline sheet via [changeTimeFinished] when
     * [useInlineLoader], otherwise hides the bottom-sheet loader.
     *
     * Clears the route-info cache first: a time change can re-sequence a
     * Recommendations segment's steps (a different step becomes first), and the
     * cached routes are keyed by segmentIndex only, not by step order — stale
     * routes would otherwise be re-stamped onto the rebuilt item, most visibly
     * as the wrong "distance to first step" label.
     */
    private suspend fun reloadTimelineAndFinishTimeChange(
        useInlineLoader: Boolean,
        applyLocalFallback: () -> Boolean
    ) {
        clearRouteInfoCache()
        runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash)) }
            .onSuccess { timeline -> processFetchedTimeline(timeline) }
            .onFailure {
                if (applyLocalFallback()) republishCurrentTimeline()
            }
        if (!useInlineLoader) hideLottieLoading()
        if (useInlineLoader) _changeTimeFinished.value = true
    }

    private fun applyLocalSegmentTimeUpdate(
        segmentIndex: Int,
        newStartTime: String,
        newEndTime: String?,
        newDate: String? = null,
        newPrice: Double? = null
    ): Boolean {
        val tl = _timeline.value ?: return false
        val segment = tl.tripProfile?.segments?.getOrNull(segmentIndex) ?: return false
        availabilityCheckManager.invalidatePricesFor(segment.additionalData?.activityId)
        segment.startDate = applyDateAndTime(segment.startDate, newDate, newStartTime)
        segment.endDate = newEndTime?.let { applyDateAndTime(segment.endDate, newDate, it) }
            ?: segment.startDate
        segment.additionalData?.let { add ->
            add.startDatetime = applyDateAndTime(add.startDatetime, newDate, newStartTime)
            add.endDatetime = newEndTime?.let { applyDateAndTime(add.endDatetime, newDate, it) }
                ?: add.startDatetime
            if (newPrice != null) add.price = newPrice
        }
        return true
    }

    /**
     * Rewrites [original]'s date and time. When [newDate] ("yyyy-MM-dd") is given
     * it replaces the date prefix; otherwise the existing date is kept and only
     * the HH:mm portion is replaced.
     */
    private fun applyDateAndTime(original: String?, newDate: String?, newHourMinute: String): String? {
        if (!newDate.isNullOrBlank()) return "$newDate $newHourMinute"
        return replaceHourMinute(original, newHourMinute)
    }

    /**
     * Replaces the HH:mm portion of a `yyyy-MM-dd HH:mm[:ss]` datetime string
     * with [newHourMinute]. Returns the input unchanged when the date prefix
     * is missing or malformed — callers fall back to a full refresh in that
     * case rather than writing a bad value.
     */
    private fun replaceHourMinute(original: String?, newHourMinute: String): String? {
        if (original.isNullOrBlank()) return original
        val datePart = original.take(10)
        if (datePart.length < 10 || datePart[4] != '-' || datePart[7] != '-') return original
        return "$datePart $newHourMinute"
    }

    fun clearChangeTimePickerStep() {
        _showChangeTimePickerStep.value = null
    }

    /** Clears the one-shot [changeTimeFinished] event. */
    fun resetChangeTimeFinished() {
        _changeTimeFinished.value = null
    }

    // =====================
    // UI ACTIONS
    // =====================

    fun toggleMapMode() {
        val newMapMode = !(_isMapMode.value ?: false)
        _isMapMode.value = newMapMode

        if (newMapMode) {
            TRPAnalytics.log(
                TRPAnalyticsEvent.MAP_OPENED,
                mapOf(
                    TRPAnalyticsParam.TRIP_HASH to _tripHash,
                    TRPAnalyticsParam.DAY_INDEX to _selectedDayIndex.value
                )
            )
            updateMapSteps()
        }
    }

    fun showAddPlan() {
        TRPAnalytics.log(
            TRPAnalyticsEvent.ADD_PLAN_OPENED,
            mapOf(
                TRPAnalyticsParam.TRIP_HASH to _tripHash,
                TRPAnalyticsParam.DAY_INDEX to _selectedDayIndex.value
            )
        )
        _showAddPlanSheet.value = true
    }

    fun hideAddPlan() {
        _showAddPlanSheet.value = false
    }

    /** Screens that add plans through their own view models; the timeline gates their entry instead. */
    enum class PlanEntry { ADD_PLAN, SAVED_PLANS }

    private var planEntryPending = false

    /**
     * Asks to open a plan-add screen. While the background sync runs, the full-screen loader
     * is shown and [openPlanEntry] fires once the sync has finished.
     *
     * @return true when the caller may open the screen right away.
     */
    fun requestPlanEntry(entry: PlanEntry): Boolean {
        if (writesRunImmediately) return true
        if (planEntryPending) return false

        planEntryPending = true
        showLottieLoading()
        launchGatedWrite(
            onRefreshFailed = { error ->
                planEntryPending = false
                hideLottieLoading()
                _error.value = userErrorText(error)
            }
        ) {
            planEntryPending = false
            hideLottieLoading()
            _openPlanEntry.value = entry
        }
        return false
    }

    /** Clears the one-shot [openPlanEntry] event. */
    fun clearOpenPlanEntry() {
        _openPlanEntry.value = null
    }

    fun onAddPlanComplete(data: AddPlanData) {
        _showAddPlanSheet.value = false
        when (data.mode) {
            AddPlanMode.SMART, AddPlanMode.SMART_RECOMMENDATIONS -> createSmartRecommendationSegment(
                data
            )

            AddPlanMode.MANUAL -> {
                if (data.selectedPoi != null) {
                    createManualPoiStep(data)
                } else {
                    _launchPoiSelection.value = data
                }
            }

            AddPlanMode.NONE -> {
            }
        }
    }

    fun selectCity(city: City) {
        _selectedCity.value = city
        updateDisplayItems()
    }

    fun showNearMePois() {
        // TODO: Implement Near Me POI fetching based on user location
    }

    fun clearPoiSelectionTrigger() {
        _launchPoiSelection.value = null
    }

    /**
     * Clears any selected marker / preview card. The map redraws its marker
     * selection and the bottom preview list collapses to its idle state.
     */
    fun clearMapSelection() {
        selectedStepId = null
        val currentMapSteps = _mapSteps.value?.toMutableList() ?: return
        currentMapSteps.forEach { it.isSelected = false }
        _mapSteps.value = currentMapSteps
        updateMapBottomItems()
    }

    /**
     * Called when a marker is focused (user taps on bottom list item or marker).
     * Shows Main View button if there are multiple cities in the selected day.
     */
    fun onMarkerFocused() {
        if (hasMultipleCitiesInSelectedDay) {
            _showMainViewButton.value = true
        }
    }

    /**
     * Called when Main View button is clicked.
     * Hides the button and resets to city markers mode (camera will be reset by the Activity).
     */
    fun onMainViewClicked() {
        _showMainViewButton.value = false
        resetToOverviewMode()
    }

    /**
     * Called when zoom level changes on the map.
     * Automatically switches between city markers and step markers mode based on zoom threshold.
     *
     * @param zoomLevel Current zoom level from the map
     */
    fun onZoomLevelChanged(zoomLevel: Double) {
        if (!hasMultipleCitiesInSelectedDay) return

        val shouldShowStepMarkers = zoomLevel > MULTI_CITY_ZOOM_THRESHOLD

        if (shouldShowStepMarkers == isShowingStepMarkersInMultiCity) return

        isShowingStepMarkersInMultiCity = shouldShowStepMarkers

        if (shouldShowStepMarkers) {
            _mapMarkersMode.value = MapMarkersMode.STEP_MARKERS
            _showMainViewButton.value = true
        } else {
            _mapMarkersMode.value = MapMarkersMode.CITY_MARKERS
            _showMainViewButton.value = false
        }
    }

    /**
     * Selects a step on the map by its ID, updating the selection state in
     * mapSteps and mapBottomItems.
     *
     * @param stepId    The poiId of the step to select
     * @param allowToggle  When true (marker tap), re-selecting the same step clears the selection
     */
    @JvmOverloads
    fun selectStepOnMap(stepId: String, allowToggle: Boolean = false) {
        if (allowToggle && selectedStepId == stepId) {
            clearMapSelection()
            return
        }
        selectedStepId = stepId

        val currentMapSteps = _mapSteps.value?.toMutableList() ?: return
        var stepCityIndex = 0

        currentMapSteps.forEach { step ->
            if (step.poiId == stepId) {
                step.isSelected = true
                stepCityIndex = step.cityIndex
            } else if (step.cityIndex == stepCityIndex) {
                step.isSelected = false
            }
        }

        val selectedStep = currentMapSteps.find { it.poiId == stepId }
        if (selectedStep != null) {
            currentMapSteps.forEach { step ->
                if (step.cityIndex == selectedStep.cityIndex && step.poiId != stepId) {
                    step.isSelected = false
                }
            }
        }

        _mapSteps.value = currentMapSteps

        val currentBottomItems = _mapBottomItems.value?.map { item ->
            item.copy(isSelected = item.id == stepId)
        }
        currentBottomItems?.let { _mapBottomItems.value = it }

        if (_mapMarkersMode.value == MapMarkersMode.CITY_MARKERS) {
            isShowingStepMarkersInMultiCity = true
            _mapMarkersMode.value = MapMarkersMode.STEP_MARKERS
        }
    }

    /**
     * Resets to overview mode (city markers + selected step marker).
     * Called when Main View button is clicked.
     */
    fun resetToOverviewMode() {
        isShowingStepMarkersInMultiCity = false
        _mapMarkersMode.value = if (hasMultipleCitiesInSelectedDay) {
            MapMarkersMode.CITY_MARKERS
        } else {
            MapMarkersMode.STEP_MARKERS
        }
    }

    /**
     * Returns the currently selected step as a MapStep for display.
     * Used in city markers mode to show the selected step marker.
     */
    fun getSelectedStepMarker(): MapStep? {
        val stepId = selectedStepId ?: return null

        val existingStep = _mapSteps.value?.find { it.poiId == stepId }

        return existingStep?.let { step ->
            MapStep().apply {
                poiId = step.poiId
                name = step.name
                coordinate = step.coordinate
                position = step.position
                group = step.group
                markerIcon = step.markerIcon
                isOffer = step.isOffer
                isSelected = true
                cityIndex = step.cityIndex
                isCityMarker = false
            }
        }
    }

    /**
     * Updates city markers LiveData for multi-city overview mode.
     */
    private fun updateCityMarkers() {
        val items = _displayItems.value ?: emptyList()
        _cityMarkers.value = mapItemMapper.buildCityMarkers(items)
    }

    // =====================
    // SDK CALLBACKS - Host App Communication
    // =====================

    /**
     * Called when user taps on an activity card.
     * Forwards activity detail request to host app.
     *
     * @param activityId ID of the tapped activity
     */
    fun onActivityDetailRequested(activityId: String, itemName: String? = null, source: String? = null) {
        logClickEvent(
            TRPAnalyticsEvent.ACTIVITY_DETAIL_CLICK,
            activityId,
            TRPAnalyticsItemType.ACTIVITY,
            itemName,
            source
        )
        TRPCore.notifyActivityDetailRequested(activityId)
    }

    /**
     * Called when user taps on a booked_activity card.
     * Forwards booking detail request to host app.
     *
     * @param bookingId ID of the tapped booking
     */
    fun onBookingDetailRequested(bookingId: String, itemName: String? = null, source: String? = null) {
        logClickEvent(
            TRPAnalyticsEvent.BOOKING_DETAIL_CLICK,
            bookingId,
            TRPAnalyticsItemType.BOOKED_ACTIVITY,
            itemName,
            source
        )
        TRPCore.notifyBookingDetailRequested(bookingId)
    }

    /**
     * Called when user taps "Reserve" or "Book" button.
     * Forwards reservation request to host app.
     *
     * @param activityId ID of the activity to be reserved
     * @param date Date of the activity in "yyyy-MM-dd" format (null if not available)
     */
    fun onActivityReservationRequested(
        activityId: String,
        date: String? = null,
        itemName: String? = null,
        source: String? = null
    ) {
        logClickEvent(
            TRPAnalyticsEvent.RESERVE_CLICK,
            activityId,
            TRPAnalyticsItemType.ACTIVITY,
            itemName,
            source,
            mapOf(TRPAnalyticsParam.DATE to date)
        )
        TRPCore.notifyActivityReservationRequested(activityId, date)
    }

    /**
     * Called when SDK is dismissed (back pressed).
     * Forwards dismissed notification to host app.
     */
    fun onSDKDismissed() {
        TRPCore.notifySDKDismissed()
    }

    // =====================
    // ANALYTICS
    // =====================

    private var lastLoggedLoadedTripHash: String? = null

    private fun timelineParams(): Map<String, Any?> = mapOf(
        TRPAnalyticsParam.TRIP_HASH to _tripHash,
        TRPAnalyticsParam.DAY_INDEX to _selectedDayIndex.value
    )

    private fun logTimelineCreated(itineraryData: ItineraryWithActivities) {
        TRPAnalytics.log(
            TRPAnalyticsEvent.TIMELINE_CREATED,
            mapOf(
                TRPAnalyticsParam.TRIP_HASH to _tripHash,
                TRPAnalyticsParam.START_DATE to itineraryData.startDatetime,
                TRPAnalyticsParam.END_DATE to itineraryData.endDatetime,
                TRPAnalyticsParam.RESERVATION_COUNT to (itineraryData.tripItems?.size ?: 0)
            )
        )
    }

    /** Logs [TRPAnalyticsEvent.TIMELINE_LOADED] once per trip hash; refreshes of the same timeline stay silent. */
    private fun logTimelineLoaded(timeline: Timeline) {
        if (timeline.tripHash == lastLoggedLoadedTripHash) return
        lastLoggedLoadedTripHash = timeline.tripHash
        TRPAnalytics.log(
            TRPAnalyticsEvent.TIMELINE_LOADED,
            mapOf(
                TRPAnalyticsParam.TRIP_HASH to timeline.tripHash,
                TRPAnalyticsParam.CITY_ID to timeline.city?.id,
                TRPAnalyticsParam.CITY_NAME to timeline.city?.name,
                TRPAnalyticsParam.DAY_COUNT to calculateAvailableDays(timeline).size,
                TRPAnalyticsParam.RESERVATION_COUNT to (timeline.tripProfile?.segments?.size ?: 0)
            )
        )
    }

    private fun logStepEvent(
        event: String,
        step: com.tripian.one.api.timeline.model.TimelineStep,
        extra: Map<String, Any?> = emptyMap()
    ) {
        val isPoi = step.stepType == "poi"
        TRPAnalytics.log(
            event,
            timelineParams() + mapOf(
                TRPAnalyticsParam.ITEM_ID to (step.poi?.additionalData?.productId ?: step.poi?.id),
                TRPAnalyticsParam.ITEM_TYPE to if (isPoi) TRPAnalyticsItemType.POI else TRPAnalyticsItemType.ACTIVITY,
                TRPAnalyticsParam.ITEM_NAME to step.poi?.name
            ) + extra
        )
    }

    private fun logSegmentEvent(
        event: String,
        segment: TimelineSegment,
        extra: Map<String, Any?> = emptyMap()
    ) {
        val isBooked = segment.segmentType == "booked_activity"
        TRPAnalytics.log(
            event,
            timelineParams() + mapOf(
                TRPAnalyticsParam.ITEM_ID to (segment.additionalData?.activityId ?: segment.additionalData?.bookingId),
                TRPAnalyticsParam.ITEM_TYPE to if (isBooked) TRPAnalyticsItemType.BOOKED_ACTIVITY else TRPAnalyticsItemType.ACTIVITY,
                TRPAnalyticsParam.ITEM_NAME to segment.title
            ) + extra
        )
    }

    private fun logClickEvent(
        event: String,
        itemId: String,
        itemType: String,
        itemName: String?,
        source: String?,
        extra: Map<String, Any?> = emptyMap()
    ) {
        TRPAnalytics.log(
            event,
            timelineParams() + mapOf(
                TRPAnalyticsParam.ITEM_ID to itemId,
                TRPAnalyticsParam.ITEM_TYPE to itemType,
                TRPAnalyticsParam.ITEM_NAME to itemName,
                TRPAnalyticsParam.SOURCE to (source ?: TRPAnalyticsScreen.TIMELINE)
            ) + extra
        )
    }

    private fun analyticsStepById(stepId: Int): com.tripian.one.api.timeline.model.TimelineStep? =
        _timeline.value?.plans
            ?.asSequence()
            ?.flatMap { it.steps.orEmpty().asSequence() }
            ?.firstOrNull { it.id == stepId }

    // =====================
    // MAP INTEGRATION
    // =====================

    private fun updateMapSteps() {
        val items = _displayItems.value ?: return

        val result = mapItemMapper.buildMapSteps(items)

        if (selectedStepId == null) {
            selectedStepId = result.firstStepIdOfFirstCity
        }

        hasMultipleCitiesInSelectedDay = result.hasMultipleCities

        isShowingStepMarkersInMultiCity = false

        _showMainViewButton.value = false

        _mapMarkersMode.value = if (hasMultipleCitiesInSelectedDay) {
            MapMarkersMode.CITY_MARKERS
        } else {
            MapMarkersMode.STEP_MARKERS
        }

        _mapSteps.value = result.mapSteps

        updateCityMarkers()

        updateMapBottomItems()

        if (usesFlatTimeline) {
            publishFlatMapRoutes(items)
        } else {
            calculateMapRoutes(result.mapSteps)
        }
    }

    /**
     * Routes the day's located, ordered map items city by city so the map can draw
     * walking/driving legs. Flexible items have no place in the sequence and are skipped.
     * No-op unless the host draws routes.
     */
    private fun calculateMapRoutes(mapSteps: List<MapStep>) {
        mapRoutesJob?.cancel()
        _mapRoutes.value = emptyList()
        if (!TRPCore.host.drawsRoutesOnMap()) return

        val cityGroups = mapSteps
            .filter { !it.isCityMarker && !it.isFlexible }
            .groupBy { it.cityIndex }
            .values
            .map { group -> group.mapNotNull { it.coordinate } }
            .filter { it.size > 1 }
        if (cityGroups.isEmpty()) return

        mapRoutesJob = viewModelScope.launch {
            val legs = cityGroups.flatMap { coordinates ->
                runCatching {
                    getTimelineStepRoutesUseCase(GetTimelineStepRoutesUseCase.Params.forCoordinates(coordinates))
                }.getOrDefault(emptyList())
            }
            _mapRoutes.value = legs
        }
    }

    // =====================
    // FLAT TIMELINE ROUTES
    // =====================

    /**
     * Requests legs for every city chain of [items] with no cached result and no
     * request in flight. Arrived legs are cached under the chain key and the day is
     * re-laid out so its separators and map route appear. A chain whose rows only
     * changed time keeps its key, so no request is repeated for it.
     */
    private fun requestMissingFlatRoutes(items: List<TimelineDisplayItem>) {
        FlatRouteChain.collect(items)
            .filter { it.isRoutable && it.key !in flatRouteCache && it.key !in flatRouteJobs }
            .forEach { chain ->
                flatRouteJobs[chain.key] = viewModelScope.launch {
                    val legs = runCatching {
                        getTimelineStepRoutesUseCase(
                            GetTimelineStepRoutesUseCase.Params(
                                chain.waypoints.map {
                                    GetTimelineStepRoutesUseCase.Waypoint(it.coordinate, it.id)
                                }
                            )
                        )
                    }.getOrNull()
                    flatRouteJobs.remove(chain.key)
                    if (legs != null) {
                        flatRouteCache[chain.key] = legs
                        relayoutWithFlatRoutes()
                    }
                }
            }
    }

    /** Re-renders the day with the legs now cached, leaving the map selection state untouched. */
    private fun relayoutWithFlatRoutes() {
        val items = publishDisplayItems() ?: return
        publishFlatMapRoutes(items)
    }

    /**
     * Draws the cached legs of the day's chains on the map. The starting point has no
     * marker, so its leg is shown in the list only.
     */
    private fun publishFlatMapRoutes(items: List<TimelineDisplayItem>) {
        mapRoutesJob?.cancel()
        if (!TRPCore.host.drawsRoutesOnMap()) {
            _mapRoutes.value = emptyList()
            return
        }
        _mapRoutes.value = FlatRouteChain.collect(items)
            .flatMap { chain -> flatRouteCache[chain.key].orEmpty() }
            .filter { it.fromStepId != null }
    }

    /**
     * Alerts once per plan when generation finished without finding any place for
     * the selected day; the list simply stays without rows for that plan.
     */
    private fun reportPlanGeneratedWithoutPois() {
        val timeline = _timeline.value ?: return
        val days = _availableDays.value ?: return
        val dateStr = days.getOrNull(_selectedDayIndex.value ?: 0)?.toApiDateString() ?: return
        val emptyPlan = timeline.tripProfile?.segments
            ?.asSequence()
            ?.filter { it.startDate?.startsWith(dateStr) == true && it.title != "TimelineDate" }
            ?.filter { it.segmentType == SegmentType.ITINERARY || it.segmentType == SegmentType.GENERATED }
            ?.mapNotNull { timeline.planFor(it) }
            ?.firstOrNull { it.generatedWithoutPois && it.id !in emptyRecommendationPlanIds }
            ?: return
        emptyRecommendationPlanIds.add(emptyPlan.id)
        _error.value = getLanguageForKey(LanguageConst.ADD_PLAN_NO_RECOMMENDATIONS)
            .takeIf { it.isNotBlank() && it != LanguageConst.ADD_PLAN_NO_RECOMMENDATIONS }
            ?: NO_RECOMMENDATIONS_FALLBACK
    }

    /**
     * Updates the map bottom items LiveData via [MapItemMapper.buildMapBottomItems].
     * The mapper auto-selects the first item per city that has a real map marker.
     */
    private fun updateMapBottomItems() {
        val items = _displayItems.value ?: return
        val markerIds = _mapSteps.value?.mapNotNull { it.poiId }?.toSet() ?: emptySet()
        _mapBottomItems.value = mapItemMapper.buildMapBottomItems(items, markerIds)
    }

    // =====================
    // MANUAL POI
    // =====================

    private fun createManualPoiStep(data: AddPlanData) {
        // TODO: Implement manual POI step creation
        showLoading()

        refreshTimeline()
        hideLoading()
    }

    // =====================
    // HELPERS
    // =====================

    fun hasSingleCity(): Boolean = (_cities.value?.size ?: 0) <= 1

    /**
     * City the AddPlan flow starts on: the one the selected day belongs to, so a
     * multi-city trip doesn't offer the first city's catalog on another city's day.
     */
    fun getSelectedCity(): City? = cityOfSelectedDay() ?: _cities.value?.firstOrNull()

    /**
     * The host's destination list owns the day → city mapping (a destination
     * carries the dates spent in it); segments only fill the gap for days the
     * host didn't describe.
     */
    private fun cityOfSelectedDay(): City? {
        val days = _availableDays.value ?: return null
        val date = days.getOrNull(_selectedDayIndex.value ?: 0) ?: return null
        return cityOfDay(date)
    }

    /**
     * IANA timezone of the city [date] belongs to, falling back to the trip's first city;
     * null when no city or zone is known, in which case callers use the device zone.
     */
    fun timeZoneIdForDay(date: Date): String? {
        val city = cityOfDay(date) ?: _cities.value?.firstOrNull() ?: return null
        return CityTimeZones.timezoneFor(city.id) ?: city.timezone
    }

    /** "yyyy-MM-dd" of every trip day mapped to its [timeZoneIdForDay]; days with no known zone are left out. */
    fun timeZoneIdsByDay(): Map<String, String> =
        _availableDays.value.orEmpty().mapNotNull { day ->
            timeZoneIdForDay(day)?.let { day.toApiDateString() to it }
        }.toMap()

    private fun cityOfDay(date: Date): City? {
        val dateStr = date.toApiDateString()

        val destinationCityId = itinerary?.destinationItems
            ?.firstOrNull { item -> item.dates?.any { it.take(10) == dateStr } == true }
            ?.let { item -> item.cityId ?: resolveCityIdForDestination(item) }

        val segmentCityId = _timeline.value?.tripProfile?.segments
            ?.asSequence()
            ?.filter { it.startDate?.startsWith(dateStr) == true }
            ?.mapNotNull { it.cityId?.takeIf { id -> id > 0 } }
            ?.firstOrNull()

        val cityId = (destinationCityId ?: segmentCityId)?.takeIf { it > 0 } ?: return null
        return _cities.value?.firstOrNull { it.id == cityId }
            ?: tripRepository.getCachedCityById(cityId)
    }

    private fun resolveCityIdForDestination(item: SegmentDestinationItem): Int? {
        val byCoordinate = item.getCoordinateObject()?.let { coord ->
            tripRepository.findCityByCoordinate(coord.lat, coord.lng)
        }
        return (byCoordinate ?: tripRepository.findCityByName(item.title, item.countryName))?.id
    }

    /**
     * Returns the city coordinate as a Mapbox Point for map centering.
     * Used when map has no items (empty day) to center on city instead of 0,0.
     */
    fun getSelectedDayCityCoordinate(): Point? {
        val city = getSelectedCity()
        val coord = city?.coordinate
        return if (coord != null && coord.lat != 0.0 && coord.lng != 0.0) {
            Point.fromLngLat(coord.lng, coord.lat)
        } else null
    }

    /**
     * Returns the coordinate for the given cityId, used to center the camera on a
     * bottom-list item that has no map marker (no exact location). Returns null when
     * the city has no usable coordinate.
     */
    fun getCityCoordinate(cityId: Int?): Coordinate? {
        if (cityId == null) return null
        val city = _cities.value?.find { it.id == cityId } ?: return null
        val coord = city.coordinate ?: return null
        return if (coord.lat != 0.0 && coord.lng != 0.0) coord else null
    }

    /**
     * Returns the map coordinates (as Mapbox Points) of every located step in the
     * given city. Used to fit the camera to a city's steps when its marker is
     * tapped, mirroring the single-city map's fit-to-all-markers behavior.
     */
    fun getStepCoordinatesForCity(cityId: Int?): List<Point> {
        if (cityId == null) return emptyList()
        return _mapSteps.value
            ?.filter { !it.isCityMarker && it.cityId == cityId }
            ?.mapNotNull { it.coordinate }
            ?.filter { it.lat != 0.0 && it.lng != 0.0 }
            ?.map { Point.fromLngLat(it.lng, it.lat) }
            ?: emptyList()
    }

    fun getItinerary(): ItineraryWithActivities? = itinerary

    /**
     * Returns favorites that haven't been added as booked_activity or reserved_activity,
     * have a valid city mapping (cityName matches a resolved destination), and haven't
     * been locally removed from saved plans. Used when opening SavedPlans screen.
     */
    fun getFilteredFavorites(): List<SegmentFavoriteItem> {
        val favourites = itinerary?.favouriteItems ?: return emptyList()

        val plannedKeys = _timeline.value
            ?.plannedActivities()
            ?.mapNotNull { ActivityIdFormat.matchKey(it.productId) }
            ?.toSet()
            .orEmpty()

        val removedBaseIds = com.tripian.trpcore.util.RemovedFavoritesStore
            .removedBaseIds(preferences, _tripHash)

        return favourites.filter { favourite ->
            val baseId = ActivityIdFormat.base(favourite.activityId)
            ActivityIdFormat.matchKey(baseId) !in plannedKeys &&
                baseId !in removedBaseIds &&
                (favourite.cityId?.takeIf { it > 0 }
                    ?: getResolvedCityId(favourite.cityName)) != null
        }
    }

    /**
     * Returns the resolved cityId for a given cityName.
     * Uses the cityNameToIdMap built from resolved destinations.
     * @param cityName The city name from host app data
     * @return Our system's cityId, or null if not found
     */
    fun getResolvedCityId(cityName: String?): Int? {
        if (cityName.isNullOrBlank()) return null
        return cityNameToIdMap[cityName.cityNameKey()]
    }

    /**
     * Returns a copy of the cityName to cityId mapping.
     * Used to pass resolved city mappings to other screens (e.g., SavedPlans)
     */
    fun getCityNameToIdMap(): Map<String, Int> = cityNameToIdMap.toMap()

    fun getSelectedDate(): Date? {
        val days = _availableDays.value ?: return null
        val index = _selectedDayIndex.value ?: 0
        return if (index < days.size) days[index] else null
    }

    /** True when the currently-viewed day is before the current day of its city's clock. */
    val isSelectedDayPast: Boolean
        get() = getSelectedDate()?.let { CityTimeZones.isDayInPast(it, timeZoneIdForDay(it)) } == true

    fun getBookedActivities(): List<TimelineSegment> {
        return _timeline.value?.tripProfile?.segments
            ?.filter {
                it.segmentType == SegmentType.BOOKED_ACTIVITY ||
                        it.segmentType == SegmentType.RESERVED_ACTIVITY ||
                        it.segmentType == SegmentType.MANUAL_POI
            } ?: emptyList()
    }

    /**
     * Traveler count the add-plan flow starts with: the largest party (adults plus
     * children) among the host's bookings, read from the itinerary the SDK was opened
     * with or from the booked-activity segments already on the timeline. 1 without bookings.
     */
    fun defaultTravelerCount(): Int {
        val fromHostBookings = itinerary?.tripItems.orEmpty().maxOfOrNull { it.adultCount + it.childCount }
        val fromBookedSegments = _timeline.value?.tripProfile?.segments.orEmpty()
            .filter { it.segmentType == SegmentType.BOOKED_ACTIVITY }
            .maxOfOrNull { it.adults + it.children }
        return (fromHostBookings ?: fromBookedSegments ?: 1).coerceAtLeast(1)
    }

    fun isTimelineGenerated(): Boolean {
        return _timeline.value.isGenerated()
    }

    // =====================
    // ROUTE CALCULATION
    // =====================

    /**
     * Calculate routes for a Recommendations segment. Routes are cached by
     * segmentIndex; failures are silent (steps display without route info).
     *
     * @param recommendations The Recommendations item to calculate routes for
     */
    fun calculateRoutesForRecommendations(recommendations: TimelineDisplayItem.Recommendations) {
        val segmentIndex = recommendations.segmentIndex ?: return

        if (_routeInfoCache.containsKey(segmentIndex)) {
            updateRecommendationsWithRouteInfo(segmentIndex)
            return
        }

        if (recommendations.steps.isEmpty()) return

        viewModelScope.launch {
            runCatching {
                getTimelineStepRoutesUseCase(
                    GetTimelineStepRoutesUseCase.Params.forSteps(
                        startingPointCoordinate = recommendations.startingPointCoordinate,
                        steps = recommendations.steps
                    )
                )
            }
                .onSuccess { routeInfoList ->
                    _routeInfoCache[segmentIndex] = routeInfoList
                    updateRecommendationsWithRouteInfo(segmentIndex)
                }
                .onFailure { }
        }
    }

    /**
     * Updates the display items with route info from cache.
     * Finds the Recommendations item with matching segmentIndex and updates its routeInfoList.
     */
    private fun updateRecommendationsWithRouteInfo(segmentIndex: Int) {
        val routeInfoList = _routeInfoCache[segmentIndex] ?: return
        val currentItems = _displayItems.value?.toMutableList() ?: return

        val updatedItems = currentItems.map { item ->
            if (item is TimelineDisplayItem.Recommendations && item.segmentIndex == segmentIndex) {
                item.copy(routeInfoList = routeInfoList)
            } else {
                item
            }
        }

        _displayItems.value = updatedItems

        _routeInfoUpdated.value = segmentIndex
    }

    /**
     * Clears the route info update notification.
     * Should be called after UI has processed the update.
     */
    fun clearRouteInfoUpdate() {
        _routeInfoUpdated.value = null
    }

    /**
     * Clears the route info cache.
     * Called when timeline is refreshed to ensure fresh data.
     */
    private fun clearRouteInfoCache() {
        _routeInfoCache.clear()
    }

    // =====================
    // ONBOARDING
    // =====================

    /**
     * Checks if onboarding should be shown based on user preferences.
     */
    fun shouldShowOnboarding(): Boolean {
        if (onboardingCompleted) return false
        // Host policy: a host with its own onboarding suppresses the SDK's.
        if (!TRPCore.host.showsOnboarding()) return false

        val dismissed = preferences.getBoolean(Preferences.Keys.ONBOARDING_DISMISSED_PERMANENTLY, false)
        val hasSeen = preferences.getBoolean(Preferences.Keys.ONBOARDING_HAS_SEEN, false)
        val count = preferences.getInt(Preferences.Keys.ONBOARDING_CONTINUE_COUNT, 0)

        if (dismissed) return false
        if (!hasSeen) return true
        return count < 3
    }

    /**
     * Triggers showing onboarding if needed. Called after languages are loaded.
     * The full-screen loader is hidden first so it doesn't sit on top of the
     * onboarding sheet.
     */
    fun checkAndShowOnboarding() {
        if (shouldShowOnboarding()) {
            hideLottieLoading()
            _showOnboarding.value = true
        } else {
            onOnboardingComplete()
        }
    }

    /**
     * Called when onboarding is completed (either by Continue or Skip).
     * Defensively kicks off the fetch chain if no timeline is loaded yet.
     */
    fun onOnboardingComplete() {
        onboardingCompleted = true

        if (_timeline.value == null) {
            showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_ITINERARY_PLAN, "")
            waitForLoginThenProceed {
                resolveDestinationCitiesAndProceed()
            }
        }
    }

    // ========================================
    // SYNC OPERATIONS
    // ========================================

    /**
     * Tracks whether each sync op actually mutated server state. When all
     * ops are no-ops we skip the post-sync re-fetch (and the second
     * processTimeline + availability sweep that would come with it).
     */
    private class SyncMutationTracker(
        var addMissing: Boolean = false,
        var dateRange: Boolean = false,
        var transitions: Boolean = false,
        var bookedTimes: Boolean = false,
    ) {
        val anyMutated: Boolean get() = addMissing || dateRange || transitions || bookedTimes
    }

    /**
     * Draws the first fetch and hides the full-screen loader, then runs the initial sync in
     * the background with [syncGate] closed. The sync works on an unprocessed copy of the
     * fetch's trip profile. The gate opens on every exit of the sync: success, a failed step, a failed
     * re-fetch, or cancellation.
     */
    private fun runInitialSyncThenFinalize(fetchedTimeline: Timeline) {
        syncOperationsCompleted = true
        syncGate.syncStarted()
        val syncTimeline = syncInputOf(fetchedTimeline)
        processTimeline(fetchedTimeline)
        hideLottieLoading()

        viewModelScope.launch {
            try {
                runInitialSync(syncTimeline, fetchedTimeline)
            } finally {
                syncGate.syncFinished()
            }
        }
    }

    /**
     * Raw fetch for the sync steps with its own copy of the trip profile, the only part the
     * sync reads, so processing for the screen never reaches the sync and the sync never
     * mutates what is on screen. Falls back to [timeline] itself when the copy cannot be made.
     */
    private fun syncInputOf(timeline: Timeline): Timeline =
        runCatching { timeline.withDetachedProfile() }.getOrElse {
            Log.w(RECONCILE_LOG_TAG, "sync input copy failed; sync uses the displayed timeline")
            timeline
        }

    /**
     * Initial-fetch sync: city resolution → parallel ops → sequential ops; once the
     * pipeline settles, [finalizeInitialFetch] decides whether the server state was
     * actually mutated. When tripItems and favourites are both empty, only the date
     * range is realigned. City resolution is a per-host policy: the default resolves
     * cityIds from coordinates, a host that resolved them upstream builds the map locally.
     *
     * @param syncTimeline the raw fetch every sync step reads.
     * @param shownTimeline the processed fetch on screen, used by the post-sync deletion
     *   when nothing was mutated.
     */
    private suspend fun runInitialSync(syncTimeline: Timeline, shownTimeline: Timeline) {
        val tripItems = itinerary?.tripItems ?: emptyList()
        val favouriteItems = itinerary?.favouriteItems ?: emptyList()

        if (tripItems.isEmpty() && favouriteItems.isEmpty()) {
            val dateRange = syncStep {
                updateDateRangeUseCase(
                    UpdateDateRangeUseCase.Params(_tripHash, itinerary!!, syncTimeline)
                )
            }
            finalizeInitialFetch(shownTimeline, dateRange?.mutated ?: false)
            return
        }

        val itineraryData = itinerary
        if (itineraryData != null) {
            val cityMap = TRPCore.host.resolveActivityCityMap(
                itineraryData.tripItems ?: emptyList(),
                itineraryData.favouriteItems ?: emptyList(),
                cityNameToIdMap.toMap()
            ) {
                resolveActivityCityIds(itineraryData, timelineActivityIds(syncTimeline))
                cityNameToIdMap.toMap()
            }
            cityNameToIdMap.putAll(cityMap)
        }

        val tracker = SyncMutationTracker()
        val cityMap = cityNameToIdMap.toMap()
        val transitions = runParallelSyncForInitial(
            syncTimeline,
            itinerary?.tripItems ?: tripItems,
            tracker
        )
        tracker.transitions = !transitions.isNullOrEmpty()
        runSequentialSyncForInitial(transitions, cityMap)
        finalizeInitialFetch(shownTimeline, tracker.anyMutated)
    }

    /** Runs one sync step; a failure yields null while cancellation still propagates. */
    private suspend inline fun <T> syncStep(block: () -> T): T? {
        val result = runCatching { block() }
        currentCoroutineContext().ensureActive()
        return result.getOrNull()
    }

    /**
     * Fills in the cityId of the host's booked/favourite activities and stores the
     * result back on [itinerary]. Runs in the background sync, after the first fetch
     * is already on screen.
     *
     * @param knownActivityIds activities the timeline already holds; they keep the
     *   city their segment was created with instead of being looked up again.
     */
    private suspend fun resolveActivityCityIds(
        itineraryData: ItineraryWithActivities,
        knownActivityIds: Set<String>
    ) {
        val tripItems = itineraryData.tripItems ?: emptyList()
        val favouriteItems = itineraryData.favouriteItems ?: emptyList()
        if (tripItems.isEmpty() && favouriteItems.isEmpty()) return

        runCatching {
            resolveCityIdsForActivitiesUseCase(
                ResolveCityIdsForActivitiesUseCase.Params(
                    tripItems = tripItems,
                    favouriteItems = favouriteItems,
                    existingCityMap = cityNameToIdMap.toMap(),
                    knownActivityIds = knownActivityIds
                )
            )
        }.onSuccess { result ->
            cityNameToIdMap.putAll(result.cityMap)
            // Absent lists stay absent: "host sent no tripItems" must not read as
            // "host reports no bookings", which would strip every booked segment.
            itinerary = itineraryData.copy(
                tripItems = itineraryData.tripItems?.let { result.tripItems },
                favouriteItems = itineraryData.favouriteItems?.let { result.favouriteItems }
            )
        }
    }

    /** Match keys of the activities already on the timeline as booked/reserved segments. */
    private fun timelineActivityIds(timeline: Timeline): Set<String> =
        timeline.tripProfile?.segments
            ?.mapNotNull { segment -> ActivityIdFormat.matchKey(segment.additionalData?.activityId) }
            ?.toSet()
            .orEmpty()

    /**
     * STEP 2: 4 parallel ops — transition detection, AddMissing, booked-time sync and
     * UpdateDateRange. Each reports its own mutation verdict into [tracker]. The AddMissing
     * verdict is precomputed here because the use case doesn't expose it.
     *
     * @return the detected reserved→booked transitions, null when detection failed.
     */
    private suspend fun runParallelSyncForInitial(
        initialTimeline: Timeline,
        tripItems: List<com.tripian.trpcore.domain.model.itinerary.SegmentActivityItem>,
        tracker: SyncMutationTracker
    ): List<TransitionInfo>? {
        var detectedTransitions: List<TransitionInfo>? = null

        tracker.addMissing = BookedActivityPairing
            .plan(tripItems, initialTimeline.tripProfile?.segments)
            .addableItems
            .isNotEmpty()

        coroutineScope {
            launch {
                detectedTransitions = syncStep {
                    detectReservedToBookedTransitionUseCase(
                        DetectReservedToBookedTransitionUseCase.Params(initialTimeline, tripItems)
                    )
                }
            }

            launch {
                syncStep {
                    addMissingBookedActivitiesUseCase(
                        AddMissingBookedActivitiesUseCase.Params(_tripHash, itinerary!!, initialTimeline)
                    )
                }
            }

            launch {
                syncStep {
                    syncBookedActivityTimesUseCase(
                        SyncBookedActivityTimesUseCase.Params(_tripHash, itinerary!!, initialTimeline)
                    )
                }?.let { result -> tracker.bookedTimes = result.mutated }
            }

            launch {
                syncStep {
                    updateDateRangeUseCase(
                        UpdateDateRangeUseCase.Params(_tripHash, itinerary!!, initialTimeline)
                    )
                }?.let { result -> tracker.dateRange = result.mutated }
            }
        }
        return detectedTransitions
    }

    /** STEP 3: Sequential ops — sync reserved→booked transitions if any. */
    private suspend fun runSequentialSyncForInitial(
        transitions: List<TransitionInfo>?,
        cityMap: Map<String, Int>
    ) {
        if (transitions.isNullOrEmpty()) return
        syncStep {
            syncReservedToBookedUseCase(
                SyncReservedToBookedUseCase.Params(
                    tripHash = _tripHash,
                    transitions = transitions,
                    cityNameToIdMap = cityMap,
                    itinerary = itinerary!!
                )
            )
        }
    }

    /**
     * Closes the initial sync. The first fetch is already on screen; when sync mutated the
     * server the timeline is re-fetched silently and redrawn in place. A failed re-fetch
     * keeps what is shown and skips the background deletion.
     */
    private suspend fun finalizeInitialFetch(initialTimeline: Timeline, anyMutated: Boolean) {
        if (!anyMutated) {
            runPostSyncDeletion(initialTimeline)
            return
        }

        timelineStale = true
        val freshTimeline = syncStep {
            fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash))
        } ?: return
        applySilentRefresh(freshTimeline)
        runPostSyncDeletion(freshTimeline)
    }

    /**
     * Background deletion of segments that no longer belong on the timeline —
     * see [computeBackgroundDeletionIndices] for the reasons. The union is
     * computed client-side, hidden from the UI immediately by stashing it in
     * [pendingDeletionSegmentIndices], then deleted in one descending pass. A
     * silent fetch reconciles local state with the server and clears the hidden set.
     */
    private suspend fun runPostSyncDeletion(timeline: Timeline) {
        val itineraryData = itinerary ?: return
        val indices = computeBackgroundDeletionIndices(timeline, itineraryData)
        if (indices.isEmpty()) return

        pendingDeletionSegmentIndices = indices
        updateDisplayItems()

        timelineStale = true
        syncStep {
            removeObsoleteSegmentsUseCase(
                RemoveObsoleteSegmentsUseCase.Params(_tripHash, indices)
            )
        }
        silentRefreshAfterBackgroundDeletion()
    }

    /**
     * Silently reconciles local state with the server after background deletion.
     * On failure the hidden set is kept so the UI doesn't snap items back; the
     * next successful refresh reconciles.
     */
    private suspend fun silentRefreshAfterBackgroundDeletion() {
        val fresh = syncStep {
            fetchTimelineUseCase(FetchTimelineUseCase.Params(_tripHash))
        } ?: return
        applySilentRefresh(fresh)
    }

    /**
     * Indices of segments that no longer belong on the timeline; see
     * [ObsoleteSegmentSelector] for the reasons and guards.
     */
    private fun computeBackgroundDeletionIndices(
        timeline: Timeline,
        itineraryData: com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
    ): Set<Int> {
        val selection = ObsoleteSegmentSelector.select(timeline.tripProfile?.segments, itineraryData)
        if (selection.hostIdGuardTripped) {
            Log.d(RECONCILE_LOG_TAG, "notInHostReservations skipped: host trip items missing or without activity id")
        }
        if (selection.cityGuardTripped) {
            Log.d(RECONCILE_LOG_TAG, "cityRemoved skipped: product lookup failed for a trip item")
        }
        selection.reasons.forEach { (index, reason) ->
            Log.d(RECONCILE_LOG_TAG, "remove index=$index reason=${reason.logTag}")
        }
        return selection.indices
    }

    private val ObsoleteSegmentSelector.Reason.logTag: String
        get() = when (this) {
            ObsoleteSegmentSelector.Reason.NOT_IN_HOST_RESERVATIONS -> "notInHostReservations"
            ObsoleteSegmentSelector.Reason.CITY_REMOVED -> "cityRemoved"
            ObsoleteSegmentSelector.Reason.OUT_OF_DATE_RANGE -> "outOfDateRange"
        }

    companion object {
        const val ARG_TRIP_HASH = "tripHash"
        internal const val STATE_TRIP_HASH = "state_trip_hash"
        private const val NO_RECOMMENDATIONS_FALLBACK = "No recommendations found for this area"
        private const val ITEM_REMOVED_FALLBACK = "Removed from your plan"
        private const val STEP_TYPE_ACTIVITY = "activity"
        private const val RECONCILE_LOG_TAG = "TRPReconcile"

        /** Segment types whose time window may be widened to fit a moved step. */
        private val WIDENABLE_SEGMENT_TYPES = setOf(
            SegmentType.ITINERARY,
            SegmentType.GENERATED,
            SegmentType.MANUAL_POI
        )

        // Multi-city zoom thresholds. Lower threshold = the user must zoom out
        // FARTHER before step markers collapse back into city markers.
        const val MULTI_CITY_ZOOM_THRESHOLD = 10.0
        const val CITY_MARKER_ZOOM_LEVEL = 13.0
        const val STEP_MARKER_ZOOM_LEVEL = 15.0

        // Upper bound for translation fetch on SDK launch. Beyond this, the
        // host is informed via LANGUAGE_LOAD_FAILED and the SDK closes.
        private const val LANGUAGE_RETRY_TIMEOUT_SECONDS = 30L
    }

    private fun Throwable.toErrorModel(): ErrorModel = (this as? ErrorModel)
        ?: ErrorModel().apply { errorDesc = this@toErrorModel.message ?: "" }
}
