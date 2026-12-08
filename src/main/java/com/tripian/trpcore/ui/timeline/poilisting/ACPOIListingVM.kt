package com.tripian.trpcore.ui.timeline.poilisting

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.tripian.one.api.pois.model.Poi
import com.tripian.one.api.pois.model.PoiCategoryGroup
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.analytics.TRPAnalyticsEvent
import com.tripian.trpcore.analytics.TRPAnalyticsItemType
import com.tripian.trpcore.analytics.TRPAnalyticsParam
import com.tripian.trpcore.analytics.TRPAnalyticsScreen
import com.tripian.trpcore.base.ApiErrorMapper
import com.tripian.trpcore.base.BaseViewModel
import com.tripian.trpcore.domain.GetPoiCategories
import com.tripian.trpcore.domain.manager.POICategoryManager
import com.tripian.trpcore.domain.model.timeline.AddPlanData
import com.tripian.trpcore.domain.model.timeline.FilterData
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.model.timeline.SortOption
import com.tripian.trpcore.domain.model.timeline.toDate
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import com.tripian.trpcore.domain.usecase.timeline.CreateManualPoiSegmentUseCase
import com.tripian.trpcore.domain.usecase.timeline.FetchTimelineUseCase
import com.tripian.trpcore.domain.usecase.timeline.SearchPOIsUseCase
import com.tripian.trpcore.repository.PoiRepository
import com.tripian.trpcore.ui.timeline.addplan.AddPlanConflictLiveEvaluator
import com.tripian.trpcore.ui.timeline.addplan.AddPlanConflictMessage
import com.tripian.trpcore.ui.timeline.addplan.AddPlanConfirmDecision
import com.tripian.trpcore.ui.timeline.addplan.AddPlanConfirmGate
import com.tripian.trpcore.ui.timeline.addplan.showAddPlanConflictDialog
import com.tripian.trpcore.util.event.SingleLiveEvent
import com.tripian.trpcore.util.AlertType
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.domain.model.timeline.AddPlanTimeRules
import com.tripian.trpcore.ui.timeline.addplan.TimePickerHints
import com.tripian.trpcore.util.LanguageConst
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * ACPOIListingVM
 * ViewModel for POI listing screen
 * iOS Reference: POIListingVC
 */
class ACPOIListingVM @Inject constructor(
    private val searchPOIsUseCase: SearchPOIsUseCase,
    private val createManualPoiSegmentUseCase: CreateManualPoiSegmentUseCase,
    private val fetchTimelineUseCase: FetchTimelineUseCase,
    private val getPoiCategoriesUseCase: GetPoiCategories,
    private val poiRepository: PoiRepository,
    private val timelineRepository: com.tripian.trpcore.repository.TimelineRepository,
    private val checkAddPlanScheduleUseCase: CheckAddPlanScheduleUseCase
) : BaseViewModel() {

    private val _pois = MutableLiveData<List<Poi>>()
    val pois: LiveData<List<Poi>> = _pois

    private val _poiCount = MutableLiveData<Int>()
    val poiCount: LiveData<Int> = _poiCount

    private val _hasMorePages = MutableLiveData<Boolean>()
    val hasMorePages: LiveData<Boolean> = _hasMorePages

    /** True while a search / filter / sort reload is in flight; the list shows its skeleton. */
    private val _skeletonLoading = MutableLiveData(false)
    val skeletonLoading: LiveData<Boolean> = _skeletonLoading

    private val _showTimeSelection = MutableLiveData<Poi?>()
    val showTimeSelection: LiveData<Poi?> = _showTimeSelection

    /**
     * Emitted after the manual-POI segment was created AND the timeline was
     * re-fetched successfully. Carries the POI name and the selected date so the
     * Activity can format and show the success toast. Activity sets it back to null
     * after consuming.
     */
    data class AddedToItineraryResult(val poiName: String, val selectedDate: Date)

    private val _addedToItinerarySuccess = MutableLiveData<AddedToItineraryResult?>()
    val addedToItinerarySuccess: LiveData<AddedToItineraryResult?> = _addedToItinerarySuccess

    fun clearAddedToItinerarySuccess() {
        _addedToItinerarySuccess.value = null
    }

    private val _addSegmentError = MutableLiveData<String?>()
    val addSegmentError: LiveData<String?> = _addSegmentError

    /** Message shown when the chosen day already holds the tapped place. */
    private val _addBlockedMessage = MutableLiveData<String?>()
    val addBlockedMessage: LiveData<String?> = _addBlockedMessage

    fun clearAddBlockedMessage() {
        _addBlockedMessage.value = null
    }

    /**
     * "yyyy-MM-dd" → POI ids that day already holds. Seeded from the timeline this
     * screen was opened with and kept up to date locally by [markPoiAdded].
     */
    private val poiIdsByDay: MutableMap<String, MutableList<String>> = mutableMapOf()

    /**
     * "yyyy-MM-dd" → timed plans of that day, seeded from the timeline snapshot and
     * extended locally after each add so later adds are checked against it too.
     */
    private val timeSlotsByDay: MutableMap<String, MutableList<PlannedTimeSlot>> = mutableMapOf()

    /** True from time confirmation until the add finishes. */
    private var isAddInProgress: Boolean = false

    fun clearAddSegmentError() {
        _addSegmentError.value = null
    }

    private val _conflictWarningText = MutableLiveData<String?>()

    /** Inline schedule warning of the open time sheet; null hides it. */
    val conflictWarningText: LiveData<String?> = _conflictWarningText

    private val conflictEvaluator = AddPlanConflictLiveEvaluator(
        scope = viewModelScope,
        resolveNow = checkAddPlanScheduleUseCase::resolveWithoutRoutes,
        check = { checkAddPlanScheduleUseCase(it) },
        messageFor = { AddPlanConflictMessage.text(it, ::getLanguageForKey) },
        onText = {
            _conflictWarningText.value = it
            publishInlineState()
        }
    )

    private val _addInlineState = MutableLiveData<PoiAddInlineState>()

    /** The single inline message of the open time sheet and whether it disables Confirm. */
    internal val addInlineState: LiveData<PoiAddInlineState> = _addInlineState

    private var isSelectionDuplicate = false
    private var isSelectionStartInPast = false

    /** The time sheet's selection the inline warning was last evaluated for. */
    private data class PoiSelection(val poiId: String?, val date: Date?, val startTime: String?, val endTime: String?)

    private var conflictSelection: PoiSelection? = null

    private val confirmGate = AddPlanConfirmGate(viewModelScope) { conflictEvaluator.settledText() }

    private val _addLoaderVisible = SingleLiveEvent<Boolean>()

    /** Whether the time sheet's in-sheet loader is shown while a confirmed add is checked or written. */
    val addLoaderVisible: LiveData<Boolean> = _addLoaderVisible

    private val _currentFilter = MutableLiveData(FilterData())
    val currentFilter: LiveData<FilterData> = _currentFilter

    private val _currentSort = MutableLiveData(SortOption.DEFAULT)
    val currentSort: LiveData<SortOption> = _currentSort

    private val _categoryGroups = MutableLiveData<List<PoiCategoryGroup>>()
    val categoryGroups: LiveData<List<PoiCategoryGroup>> = _categoryGroups

    /** Fires when page 1 loads or sort changes. */
    private val _scrollToTop = MutableLiveData<Boolean>()
    val scrollToTop: LiveData<Boolean> = _scrollToTop

    fun clearScrollToTop() {
        _scrollToTop.value = false
    }

    private var planData: AddPlanData? = null
    private var tripHash: String = ""
    private var cityId: Int = 0
    private var listingType: POIListingType = POIListingType.PLACES_OF_INTEREST
    private var selectedDayIndex: Int = 0
    private var currentSearchQuery: String = ""
    private var currentPage: Int = 1
    private val pageLimit: Int = 30
    private var allPois: MutableList<Poi> = mutableListOf()
    private val _loadingMore = MutableLiveData(false)
    /** True while a further page is being appended; drives the bottom loading indicator. */
    val loadingMore: LiveData<Boolean> = _loadingMore
    private var isLoadingMore: Boolean
        get() = _loadingMore.value == true
        set(value) {
            if (_loadingMore.value != value) _loadingMore.value = value
        }
    private var totalCount: Int = 0

    /** Sets up state and loads POIs. The loader is shown before category prefetch to avoid a blank-screen flash. */
    fun initialize(
        planData: AddPlanData,
        tripHash: String,
        listingType: POIListingType,
        plannedPoiIdsByDay: Map<String, List<String>> = emptyMap(),
        plannedTimeSlotsByDay: Map<String, List<PlannedTimeSlot>> = emptyMap()
    ) {
        this.planData = planData
        timeSlotsByDay.clear()
        plannedTimeSlotsByDay.forEach { (day, slots) -> timeSlotsByDay[day] = slots.toMutableList() }
        this.tripHash = tripHash
        this.cityId = planData.selectedCity?.id ?: 0
        this.listingType = listingType
        this.selectedDayIndex = planData.selectedDayIndex
        TRPAnalytics.screen(
            TRPAnalyticsScreen.POI_LISTING,
            mapOf(
                TRPAnalyticsParam.TRIP_HASH to tripHash,
                TRPAnalyticsParam.LISTING_TYPE to listingType,
                TRPAnalyticsParam.CITY_ID to cityId,
                TRPAnalyticsParam.DAY_INDEX to selectedDayIndex
            )
        )
        poiIdsByDay.clear()
        plannedPoiIdsByDay.forEach { (day, ids) -> poiIdsByDay[day] = ids.toMutableList() }

        showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_PLACES, "")

        fetchCategories()

        POICategoryManager.prefetchIfNeeded(poiRepository) {
            loadPOIs(useFullScreen = true)
        }
    }

    /**
     * Category IDs that identify "Eat & Drink" groups
     * Must match POICategoryManager.EAT_AND_DRINK_CATEGORY_IDS
     */
    private val EAT_AND_DRINK_CATEGORY_IDS = listOf(3, 4, 24)

    private fun fetchCategories() {
        viewModelScope.launch {
            runCatching { getPoiCategoriesUseCase(Unit) }
                .onSuccess { categoryModel ->
                    val allGroups = categoryModel?.groups ?: emptyList()
                    val filteredGroups = allGroups.filter { group ->
                        val groupCategoryIds = group.categories?.map { it.id } ?: emptyList()
                        val hasEatAndDrinkCategory = groupCategoryIds.any { id ->
                            EAT_AND_DRINK_CATEGORY_IDS.contains(id)
                        }
                        when (listingType) {
                            POIListingType.EAT_AND_DRINK -> hasEatAndDrinkCategory
                            POIListingType.PLACES_OF_INTEREST -> !hasEatAndDrinkCategory
                        }
                    }
                    _categoryGroups.value = filteredGroups
                }
                .onFailure { _categoryGroups.value = emptyList() }
        }
    }

    /**
     * Runs the POI search for [query], resetting pagination. Debounced by the
     * search bar, so every call here is meant to hit the service.
     */
    fun search(query: String) {
        if (currentSearchQuery == query) return
        currentSearchQuery = query
        if (query.isNotBlank()) {
            logListingEvent(TRPAnalyticsEvent.SEARCH, mapOf(TRPAnalyticsParam.QUERY to query))
        }
        resetAndSearch()
    }

    private fun logListingEvent(event: String, extra: Map<String, Any?> = emptyMap()) {
        TRPAnalytics.log(
            event,
            mapOf(
                TRPAnalyticsParam.SCREEN_NAME to TRPAnalyticsScreen.POI_LISTING,
                TRPAnalyticsParam.LISTING_TYPE to listingType,
                TRPAnalyticsParam.TRIP_HASH to tripHash
            ) + extra
        )
    }

    private fun resetAndSearch() {
        isLoadingMore = false
        loadPOIs(useFullScreen = false)
    }

    /**
     * @param useFullScreen `true` for the very first load (covers the empty-list
     *   flash with the full-screen Lottie). `false` for every subsequent fresh
     *   load — filter, sort, search — which shows the inline skeleton so the
     *   screen stays usable while loading.
     */
    fun loadPOIs(useFullScreen: Boolean = false) {
        if (cityId <= 0) return

        val isPagination = isLoadingMore
        if (!isPagination) {
            if (useFullScreen) {
                showFullScreenLoader(LanguageConst.LOADING_TEXT_GETTING_PLACES, "")
            } else {
                _skeletonLoading.value = true
            }
            currentPage = 1
        }

        val filter = _currentFilter.value ?: FilterData()
        val sort = _currentSort.value ?: SortOption.DEFAULT

        val listingTypeCategoryIds = POICategoryManager.getCategoryIds(listingType) ?: emptyList()

        val categoryIds = if (filter.selectedCategoryIds.isNotEmpty()) {
            listingTypeCategoryIds.filter { it in filter.selectedCategoryIds }
        } else {
            listingTypeCategoryIds
        }.takeIf { it.isNotEmpty() }

        val pageToFetch = if (isPagination) currentPage + 1 else 1

        val sortingBy = if (sort == SortOption.POPULARITY) null else sort.sortingBy
        val sortingType = if (sort == SortOption.POPULARITY) null else sort.sortingType

        viewModelScope.launch {
            runCatching {
                searchPOIsUseCase(
                    SearchPOIsUseCase.Params(
                        cityId = cityId,
                        search = currentSearchQuery.ifBlank { null },
                        categoryIds = categoryIds,
                        page = pageToFetch,
                        limit = pageLimit,
                        sortingBy = sortingBy,
                        sortingType = sortingType
                    )
                )
            }
                .onSuccess { response ->
                    hideLottieLoading()
                    _skeletonLoading.value = false
                    isLoadingMore = false
                    val newPois = response.data ?: emptyList()
                    totalCount = response.pagination?.total ?: newPois.size
                    if (!isPagination) {
                        allPois.clear()
                        _scrollToTop.value = true
                    }
                    allPois.addAll(newPois)
                    currentPage = pageToFetch
                    _pois.value = allPois.toList()
                    _poiCount.value = totalCount
                    _hasMorePages.value = allPois.size < totalCount
                }
                .onFailure { t ->
                    hideLottieLoading()
                    _skeletonLoading.value = false
                    isLoadingMore = false
                    showAlert(AlertType.ERROR, getLanguageForKey(ApiErrorMapper.userMessageKey(t)))
                    if (!isPagination) {
                        _pois.value = emptyList()
                        _poiCount.value = 0
                    }
                }
        }
    }

    fun loadMorePOIs() {
        if (_hasMorePages.value == true && !isLoadingMore) {
            isLoadingMore = true
            loadPOIs()
        }
    }

    /** Opens the time picker, or explains that the chosen day already holds the place. */
    fun onPOIAddClicked(poi: Poi) {
        if (isPlannedOnSelectedDay(poi)) {
            _addBlockedMessage.value = alreadyAddedOnDayText()
            return
        }
        _showTimeSelection.value = poi
    }

    private fun alreadyAddedOnDayText(): String =
        getLanguageForKey(LanguageConst.ADD_PLAN_POI_ALREADY_ADDED_DAY)
            .takeIf { it.isNotBlank() && it != LanguageConst.ADD_PLAN_POI_ALREADY_ADDED_DAY }
            ?: POI_ALREADY_ADDED_FALLBACK

    private fun isPlannedOnSelectedDay(poi: Poi): Boolean = isPlannedOn(poi, planData?.selectedDay)

    private fun isPlannedOn(poi: Poi, day: Date?): Boolean =
        PoiAddDayRules.isDuplicate(poi.id, day, poiIdsByDay)

    /** True when [poi] is planned on any trip day, matched by the same id as [isPlannedOnSelectedDay]. */
    fun isPoiPlanned(poi: Poi): Boolean {
        val poiId = poi.id ?: return false
        return poiIdsByDay.values.any { poiId in it }
    }

    /** Text of the "Added" badge shown on listing rows planned on any day. */
    fun addedBadgeLabel(): String =
        getLanguageForKey(LanguageConst.ADD_PLAN_LISTING_ADDED)
            .takeIf { it.isNotBlank() && it != LanguageConst.ADD_PLAN_LISTING_ADDED }
            ?: ADDED_BADGE_FALLBACK

    private fun markPoiAdded(poi: Poi, date: Date) {
        val day = PoiAddDayRules.dayKey(date)
        val poiId = poi.id ?: return
        poiIdsByDay.getOrPut(day) { mutableListOf() }.let { if (poiId !in it) it += poiId }
    }

    fun clearTimeSelection() {
        _showTimeSelection.value = null
    }

    /**
     * Apply filter and reload POIs
     */
    fun applyFilter(filter: FilterData) {
        _currentFilter.value = filter
        logListingEvent(
            TRPAnalyticsEvent.FILTER_APPLIED,
            mapOf(TRPAnalyticsParam.RESULT_COUNT to filter.activeFilterCount)
        )
        resetAndSearch()
    }

    /**
     * Apply sort option and reload POIs from API
     * POPULARITY: no sorting params sent (API default)
     * RATING: sends sorting params to API
     */
    fun applySort(sort: SortOption) {
        _currentSort.value = sort
        logListingEvent(TRPAnalyticsEvent.SORT_APPLIED, mapOf(TRPAnalyticsParam.SORT to sort))
        resetAndSearch()
    }

    /**
     * Clear all filters and reload POIs
     */
    fun clearFilters() {
        _currentFilter.value = FilterData()
        resetAndSearch()
    }

    /**
     * Confirm entry point of [TimeSelectionBottomSheet]: adds the chosen range right away
     * when the inline warning has no issue, otherwise after the user accepts the same text
     * in a dialog. A warning still being checked is settled first under the in-sheet loader;
     * its result is dropped when the selection changed meanwhile. Repeated confirmations
     * while one is handled are ignored.
     */
    fun onTimeConfirmed(poi: Poi, selectedDate: Date, startTime: String, endTime: String) {
        if (isAddInProgress || !confirmGate.isIdle) return
        val confirmed = PoiSelection(poi.id, selectedDate, startTime, endTime)
        if (conflictSelection != confirmed) {
            onTimeSelectionChanged(poi, selectedDate, startTime, endTime)
        }
        if (isPlannedOn(poi, selectedDate)) return
        confirmGate.request(
            isCurrent = { conflictSelection == confirmed },
            onPending = { _addLoaderVisible.value = true }
        ) { decision ->
            when (decision) {
                AddPlanConfirmDecision.Add -> addConfirmedPoi(poi, selectedDate, startTime, endTime)
                AddPlanConfirmDecision.Dropped -> _addLoaderVisible.value = false
                is AddPlanConfirmDecision.Confirm -> {
                    _addLoaderVisible.value = false
                    showAddPlanConflictDialog(
                        message = decision.message,
                        onAddAnyway = {
                            if (confirmGate.release()) addConfirmedPoi(poi, selectedDate, startTime, endTime)
                        },
                        onClosed = { confirmGate.release() }
                    )
                }
            }
        }
    }

    /** Writes the confirmed POI unless its start has passed in the city meanwhile. */
    private fun addConfirmedPoi(poi: Poi, selectedDate: Date, startTime: String, endTime: String) {
        if (isAddInProgress) return
        if (AddPlanTimeRules.isStartInPast(selectedDate, startTime, CityTimeZones.nowInCity(planData?.selectedCity))) {
            _addLoaderVisible.value = false
            _addSegmentError.value = TimePickerHints.pastTimesUnavailableText()
            return
        }
        isAddInProgress = true
        _addLoaderVisible.value = true
        createManualPoiSegment(poi, selectedDate, startTime, endTime)
    }

    /**
     * Ends the time-sheet session: a confirmation still waiting for its route check or for
     * the user's answer in the dialog is dropped.
     */
    fun onTimeSheetClosed() {
        if (confirmGate.isIdle) return
        confirmGate.reset()
        _addLoaderVisible.value = false
    }

    /** Starts a new time-sheet session: hides the warning and drops the cached route legs. */
    fun resetConflictWarning() {
        confirmGate.reset()
        conflictSelection = null
        isSelectionDuplicate = false
        isSelectionStartInPast = false
        conflictEvaluator.reset()
        publishInlineState()
    }

    /**
     * Re-evaluates the inline schedule warning for the time sheet's current selection on
     * the selected day; an incomplete or inverted range hides it.
     */
    fun onTimeSelectionChanged(poi: Poi, startTime: String?, endTime: String?) {
        onTimeSelectionChanged(poi, getSelectedDate(), startTime, endTime)
    }

    /**
     * Re-evaluates the time sheet's inline message for [selectedDate], the day picked in the
     * sheet: duplicate on that day, a start already past in the city, then a conflict against
     * that day's plans. An incomplete or inverted range only clears the conflict.
     */
    fun onTimeSelectionChanged(poi: Poi, selectedDate: Date?, startTime: String?, endTime: String?) {
        conflictSelection = PoiSelection(poi.id, selectedDate, startTime, endTime)
        isSelectionDuplicate = isPlannedOn(poi, selectedDate)
        isSelectionStartInPast = selectedDate != null && startTime != null &&
            AddPlanTimeRules.isStartInPast(selectedDate, startTime, CityTimeZones.nowInCity(planData?.selectedCity))
        publishInlineState()
        if (selectedDate == null || startTime == null || endTime == null) {
            conflictEvaluator.evaluate(null, null, emptyList())
            return
        }
        val dateString = PoiAddDayRules.dayKey(selectedDate)
        val start = "$dateString $startTime".toDate()
        val end = "$dateString $endTime".toDate()
        val candidate = if (start != null && end != null && end.after(start)) ScheduleCandidate(start, end) else null
        conflictEvaluator.evaluate(candidate, poi.coordinate, timeSlotsByDay[dateString].orEmpty())
    }

    private fun publishInlineState() {
        _addInlineState.value = PoiAddDayRules.inlineState(
            isDuplicate = isSelectionDuplicate,
            isStartInPast = isSelectionStartInPast,
            conflictText = _conflictWarningText.value,
            duplicateText = alreadyAddedOnDayText(),
            pastTimeText = TimePickerHints.pastTimesUnavailableText()
        )
    }

    /** Adds the just-created place to the local day snapshot so later adds are checked against it. */
    private fun markTimeSlotAdded(poi: Poi, dateString: String, startTime: String, endTime: String) {
        val start = "$dateString $startTime".toDate() ?: return
        val end = "$dateString $endTime".toDate() ?: return
        timeSlotsByDay.getOrPut(dateString) { mutableListOf() } += PlannedTimeSlot(
            id = "added-${poi.id}-$startTime",
            title = poi.name.orEmpty(),
            start = start,
            end = end,
            coordinate = poi.coordinate
        )
    }

    /**
     * Confirm flow from [TimeSelectionBottomSheet]: creates the manual-POI segment,
     * then re-fetches the timeline. The success event is emitted only after the
     * fetch completes. The loader is the sheet's own inline overlay, driven by
     * [addLoaderVisible]; this VM never shows a separate loader.
     */
    fun createManualPoiSegment(poi: Poi, selectedDate: Date, startTime: String, endTime: String) {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dateString = dateFormat.format(selectedDate)

        viewModelScope.launch {
            runCatching {
                createManualPoiSegmentUseCase(
                    CreateManualPoiSegmentUseCase.Params(
                        tripHash = tripHash,
                        poi = poi,
                        selectedDate = dateString,
                        startTime = startTime,
                        endTime = endTime,
                        cityId = cityId
                    )
                )
            }
                .onSuccess {
                    TRPAnalytics.log(
                        TRPAnalyticsEvent.STEP_ADDED,
                        mapOf(
                            TRPAnalyticsParam.SOURCE to TRPAnalyticsScreen.POI_LISTING,
                            TRPAnalyticsParam.LISTING_TYPE to listingType,
                            TRPAnalyticsParam.TRIP_HASH to tripHash,
                            TRPAnalyticsParam.ITEM_ID to poi.id,
                            TRPAnalyticsParam.ITEM_TYPE to TRPAnalyticsItemType.POI,
                            TRPAnalyticsParam.ITEM_NAME to poi.name,
                            TRPAnalyticsParam.DATE to dateString,
                            TRPAnalyticsParam.TIME to "$startTime-$endTime"
                        )
                    )
                    markTimeSlotAdded(poi, dateString, startTime, endTime)
                    refreshTimelineAfterSegment(poi, selectedDate)
                }
                .onFailure {
                    isAddInProgress = false
                    _addSegmentError.value = getLanguageForKey(ApiErrorMapper.userMessageKey(it))
                }
        }
    }

    /** Second leg of the add-POI flow: re-fetches and caches the timeline so the
     *  timeline screen applies it on return without a second GET, then signals success. */
    private fun refreshTimelineAfterSegment(poi: Poi, selectedDate: Date) {
        viewModelScope.launch {
            runCatching { fetchTimelineUseCase(FetchTimelineUseCase.Params(tripHash = tripHash)) }
                .also { isAddInProgress = false }
                .onSuccess { timeline ->
                    timelineRepository.cacheGeneratedTimeline(tripHash, timeline)
                    markPoiAdded(poi, selectedDate)
                    _addedToItinerarySuccess.value = AddedToItineraryResult(
                        poiName = poi.name.orEmpty(),
                        selectedDate = selectedDate
                    )
                }
                .onFailure {
                    _addSegmentError.value = getLanguageForKey(ApiErrorMapper.userMessageKey(it))
                }
        }
    }

    fun getSelectedDate(): Date? = planData?.selectedDay

    fun selectedCityTimeZone(): String? =
        CityTimeZones.timezoneFor(planData?.selectedCity?.id) ?: planData?.selectedCity?.timezone

    fun minSelectableTimeForSelectedDay(): String? {
        val day = planData?.selectedDay ?: return null
        return CityTimeZones.minSelectableTimeRounded(day, planData?.selectedCity)
    }

    fun defaultStartTimeForSelectedDay(): String? {
        val day = planData?.selectedDay ?: return null
        return CityTimeZones.defaultStartTime(day, planData?.selectedCity)
    }

    fun getAvailableDays(): List<Date> = planData?.availableDays ?: emptyList()

    fun getListingType(): POIListingType = listingType

    fun getSelectedDayIndex(): Int = selectedDayIndex

    /** Timeline day index to open after an add on [date]; the listing's day when [date] is not a trip day. */
    fun addedDayIndex(date: Date): Int =
        PoiAddDayRules.returnDayIndex(getAvailableDays(), date, getSelectedDayIndex())

    companion object {
        private const val POI_ALREADY_ADDED_FALLBACK = "This place is already in your plan on this day."
        private const val ADDED_BADGE_FALLBACK = "Added"
    }
}

/**
 * POI Listing Type
 */
enum class POIListingType {
    PLACES_OF_INTEREST,
    EAT_AND_DRINK
}
