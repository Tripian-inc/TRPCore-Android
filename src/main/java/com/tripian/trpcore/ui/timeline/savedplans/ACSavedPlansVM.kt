package com.tripian.trpcore.ui.timeline.savedplans

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.tripian.one.api.cities.model.City
import com.tripian.trpcore.analytics.TRPAnalytics
import com.tripian.trpcore.analytics.TRPAnalyticsEvent
import com.tripian.trpcore.analytics.TRPAnalyticsItemType
import com.tripian.trpcore.analytics.TRPAnalyticsParam
import com.tripian.trpcore.analytics.TRPAnalyticsScreen
import com.tripian.trpcore.base.ApiErrorMapper
import com.tripian.trpcore.base.BaseViewModel
import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.domain.model.itinerary.SegmentFavoriteItem
import com.tripian.trpcore.domain.model.timeline.AddPlanTimeRules
import com.tripian.trpcore.domain.usecase.timeline.CreateReservedActivityFromFavoriteUseCase
import com.tripian.trpcore.domain.usecase.timeline.ReservedActivityDuration
import com.tripian.trpcore.domain.usecase.timeline.WaitForGenerationUseCase
import com.tripian.trpcore.ui.timeline.addplan.TimePickerHints
import com.tripian.trpcore.util.AlertType
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.DeletedActivitiesStore
import com.tripian.trpcore.util.RemovedFavoritesStore
import com.tripian.trpcore.util.extensions.cityNameKey
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * ViewModel for Saved Plans screen.
 * Groups favorite items by city and handles adding them to the timeline.
 * Receives pre-filtered favorites from ACTimeline (already excludes reserved activities).
 */
class ACSavedPlansVM @Inject constructor(
    private val createReservedActivityFromFavoriteUseCase: CreateReservedActivityFromFavoriteUseCase,
    private val waitForGenerationUseCase: WaitForGenerationUseCase,
    private val timelineRepository: com.tripian.trpcore.repository.TimelineRepository,
    private val preferences: Preferences
) : BaseViewModel() {

    // =====================
    // LIVEDATA
    // =====================

    private val _listItems = MutableLiveData<List<SavedPlansListItem>>()
    val listItems: LiveData<List<SavedPlansListItem>> = _listItems

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _segmentCreated = MutableLiveData(false)
    val segmentCreated: LiveData<Boolean> = _segmentCreated

    /** Emitted when segment creation fails so the screen can hide the in-sheet loader. */
    private val _segmentCreationFailed = MutableLiveData<Boolean?>()
    val segmentCreationFailed: LiveData<Boolean?> = _segmentCreationFailed

    private val _showTimeSelection = MutableLiveData<SegmentFavoriteItem?>()
    val showTimeSelection: LiveData<SegmentFavoriteItem?> = _showTimeSelection

    /** Emitted after a favorite is removed; carries true when the list became empty. */
    private val _favoriteRemoved = MutableLiveData<Boolean?>()
    val favoriteRemoved: LiveData<Boolean?> = _favoriteRemoved

    // =====================
    // STATE
    // =====================

    private var favorites: List<SegmentFavoriteItem> = emptyList()
    private var tripHash: String = ""
    private var availableDays: List<Date> = emptyList()
    private var selectedDate: Date? = null
    private var pendingFavorite: SegmentFavoriteItem? = null

    /** Maps cityName (lowercase) to our system's cityId. */
    private var cityNameToIdMap: Map<String, Int> = emptyMap()

    private var plannedActivityIdsByDay: Map<String, List<String>> = emptyMap()

    // =====================
    // INITIALIZATION
    // =====================

    /**
     * Initialize with pre-filtered favorites from ACTimeline
     * @param cityNameToIdMap Mapping of cityName (lowercase) to our system's cityId
     */
    fun initialize(
        favorites: List<SegmentFavoriteItem>,
        tripHash: String,
        availableDays: List<Date>,
        cityNameToIdMap: Map<String, Int> = emptyMap(),
        plannedActivityIdsByDay: Map<String, List<String>> = emptyMap(),
        cities: List<City> = emptyList()
    ) {
        CityTimeZones.register(cities)
        this.favorites = favorites
        this.tripHash = tripHash
        this.availableDays = availableDays
        this.selectedDate = availableDays.firstOrNull()
        this.cityNameToIdMap = cityNameToIdMap
        this.plannedActivityIdsByDay = plannedActivityIdsByDay
        TRPAnalytics.screen(
            TRPAnalyticsScreen.SAVED_PLANS,
            mapOf(
                TRPAnalyticsParam.TRIP_HASH to tripHash,
                TRPAnalyticsParam.RESULT_COUNT to favorites.size
            )
        )

        processAndDisplayItems()
    }

    /** Emits an [TRPAnalyticsEvent.ACTIVITY_DETAIL_CLICK] for a tapped favorite. */
    fun logFavoriteDetailClick(favorite: SegmentFavoriteItem) {
        TRPAnalytics.log(
            TRPAnalyticsEvent.ACTIVITY_DETAIL_CLICK,
            mapOf(TRPAnalyticsParam.SOURCE to TRPAnalyticsScreen.SAVED_PLANS) + favoriteParams(favorite)
        )
    }

    private fun favoriteParams(favorite: SegmentFavoriteItem): Map<String, Any?> = mapOf(
        TRPAnalyticsParam.TRIP_HASH to tripHash,
        TRPAnalyticsParam.ITEM_ID to favorite.activityId,
        TRPAnalyticsParam.ITEM_TYPE to TRPAnalyticsItemType.FAVORITE,
        TRPAnalyticsParam.ITEM_NAME to favorite.title
    )

    /** Days that already hold a given activity; blocks them in the time selection sheet. */
    fun getPlannedActivityIdsByDay(): Map<String, List<String>> = plannedActivityIdsByDay

    /**
     * Process favorites and create grouped list items
     */
    private fun processAndDisplayItems() {
        if (favorites.isEmpty()) {
            _listItems.value = emptyList()
            return
        }

        val groupedByCity = favorites.groupBy { it.cityName }

        val items = mutableListOf<SavedPlansListItem>()

        groupedByCity.forEach { (cityName, cityFavorites) ->
            val cityId = cityFavorites.firstOrNull()?.cityId
            items.add(SavedPlansListItem.SectionHeader(cityName, cityId))

            cityFavorites.forEach { favorite ->
                items.add(SavedPlansListItem.ActivityItem(favorite))
            }
        }

        _listItems.value = items
    }

    // =====================
    // USER ACTIONS
    // =====================

    /**
     * Called when user clicks "+" button on an activity
     */
    fun onActivityAddClicked(favorite: SegmentFavoriteItem) {
        pendingFavorite = favorite
        TRPAnalytics.screen(
            TRPAnalyticsScreen.TIME_SELECTION,
            mapOf(TRPAnalyticsParam.SOURCE to TRPAnalyticsScreen.SAVED_PLANS) + favoriteParams(favorite)
        )
        _showTimeSelection.value = favorite
    }

    /**
     * Clear time selection trigger
     */
    fun clearTimeSelectionTrigger() {
        _showTimeSelection.value = null
    }

    /**
     * Creates a reserved activity segment when the user selects a time in the bottom sheet.
     * For flexible favorites the time window is resolved by the use case, so start/end are sent as null.
     * A fixed start that has already passed in the favorite's city is rejected without a request.
     */
    fun createReservedActivitySegment(
        selectedDate: Date,
        startTime: String?,
        endTime: String?,
        isFlexible: Boolean,
        slotPrice: Double? = null
    ) {
        val favorite = pendingFavorite ?: return

        val resolvedEndTime = if (isFlexible) {
            null
        } else {
            endTime ?: startTime?.let { ReservedActivityDuration.endTime(it, favorite.duration) }
        }
        val resolvedStartTime = if (isFlexible) null else startTime

        val resolvedCityId = favorite.cityId?.takeIf { it > 0 }
            ?: getResolvedCityId(favorite.cityName)

        if (!isFlexible && AddPlanTimeRules.isStartInPast(
                selectedDate,
                resolvedStartTime ?: CreateReservedActivityFromFavoriteUseCase.DEFAULT_START_TIME,
                CityTimeZones.nowForCity(resolvedCityId)
            )
        ) {
            _segmentCreationFailed.value = true
            showAlert(AlertType.ERROR, TimePickerHints.pastTimesUnavailableText())
            return
        }

        viewModelScope.launch {
            runCatching {
                createReservedActivityFromFavoriteUseCase(
                    CreateReservedActivityFromFavoriteUseCase.Params(
                        tripHash = tripHash,
                        favorite = favorite,
                        selectedDate = selectedDate,
                        startTime = resolvedStartTime,
                        endTime = resolvedEndTime,
                        resolvedCityId = resolvedCityId,
                        isFlexible = isFlexible,
                        slotPrice = slotPrice
                    )
                )
            }
                .onSuccess {
                    TRPAnalytics.log(
                        TRPAnalyticsEvent.STEP_ADDED,
                        mapOf(
                            TRPAnalyticsParam.SOURCE to TRPAnalyticsScreen.SAVED_PLANS,
                            TRPAnalyticsParam.DATE to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(selectedDate),
                            TRPAnalyticsParam.TIME to resolvedStartTime
                        ) + favoriteParams(favorite)
                    )
                    DeletedActivitiesStore.removeDeleted(preferences, tripHash, favorite.activityId)
                    waitForSegmentGeneration()
                }
                .onFailure {
                    _segmentCreationFailed.value = true
                    showAlert(AlertType.ERROR, getLanguageForKey(ApiErrorMapper.userMessageKey(it)))
                }
        }
    }

    /**
     * Waits for segment generation, caches the resulting timeline for the timeline screen,
     * then drops the added favorite and signals success. The segment is already created even
     * if polling times out, so the favorite is dropped either way.
     */
    private fun waitForSegmentGeneration() {
        viewModelScope.launch {
            val timeline = runCatching {
                waitForGenerationUseCase(WaitForGenerationUseCase.Params(tripHash))
            }.getOrNull()
            timeline?.let { timelineRepository.cacheGeneratedTimeline(tripHash, it) }
            dropAddedFavorite()
            _segmentCreated.value = true
        }
    }

    /** Removes the just-added favorite from the in-memory list and re-renders. */
    private fun dropAddedFavorite() {
        val added = pendingFavorite ?: return
        favorites = favorites.filterNot { it.activityId == added.activityId }
        processAndDisplayItems()
    }

    /**
     * Reset segment created flag
     */
    fun resetSegmentCreated() {
        _segmentCreated.value = false
        pendingFavorite = null
    }

    /**
     * Remove a favorite from saved plans. Persists the removal locally (per
     * tripHash) so it stays removed across app restarts, notifies the host with
     * the base activityId, drops it from the list and emits [favoriteRemoved].
     */
    fun removeFavorite(favorite: SegmentFavoriteItem) {
        TRPAnalytics.log(TRPAnalyticsEvent.FAVORITE_REMOVED, favoriteParams(favorite))
        RemovedFavoritesStore.addRemoved(preferences, tripHash, favorite.activityId)

        RemovedFavoritesStore.baseActivityId(favorite.activityId)?.let { baseId ->
            TRPCore.notifyActivityRemovedFromSavedPlans(baseId)
        }

        favorites = favorites.filterNot { it.activityId == favorite.activityId }
        pendingFavorite = null
        processAndDisplayItems()

        _favoriteRemoved.value = favorites.isEmpty()
    }

    /** Clears the one-shot [favoriteRemoved] event. */
    fun resetFavoriteRemoved() {
        _favoriteRemoved.value = null
    }

    /** Clears the one-shot [segmentCreationFailed] event. */
    fun resetSegmentCreationFailed() {
        _segmentCreationFailed.value = null
    }

    // =====================
    // GETTERS
    // =====================

    /**
     * Get available days for time selection
     */
    fun getAvailableDays(): List<Date> = availableDays

    /**
     * Get selected date
     */
    fun getSelectedDate(): Date? = selectedDate

    /**
     * Returns the resolved cityId for a given cityName.
     * @param cityName The city name from host app data
     * @return Our system's cityId, or null if not found
     */
    fun getResolvedCityId(cityName: String?): Int? {
        if (cityName.isNullOrBlank()) return null
        return cityNameToIdMap[cityName.cityNameKey()]
    }
}
