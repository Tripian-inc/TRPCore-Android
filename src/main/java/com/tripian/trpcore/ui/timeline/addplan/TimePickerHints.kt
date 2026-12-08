package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.util.CityTimeZones
import com.tripian.trpcore.util.LanguageConst
import java.util.Date

/**
 * Localized helper texts for the add-plan day and time pickers and time forms:
 * the picker's local-time explanation, the end-time validation messages and the
 * unavailable-days line under the day tiles.
 */
object TimePickerHints {

    const val LOCAL_TIME_HINT_FALLBACK = "Times are in the destination's local time"
    const val PAST_TIMES_UNAVAILABLE_FALLBACK =
        "Earlier times today have already passed and cannot be selected."
    const val END_TIME_CLEARED_FALLBACK =
        "End time was cleared because it must be after the start time. Please choose a new end time."
    const val END_TIME_BEFORE_START_FALLBACK = "End time must be after the start time"
    const val UNAVAILABLE_DAYS_INFO_FALLBACK =
        "Greyed-out days are either unavailable for this activity or already have it in your plan."

    /**
     * Joins the picker explanation lines: "[hint][offsetSuffix]" when the offset is known,
     * then [pastTimesLine] when present. Returns null when neither line applies.
     */
    fun composeInfoText(hint: String, offsetSuffix: String?, pastTimesLine: String?): String? {
        val lines = listOfNotNull(
            offsetSuffix?.let { "$hint$it" },
            pastTimesLine?.takeIf { it.isNotBlank() }
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /**
     * Picker explanation for a city timezone on [day]. [hasTodayFloor] is true when the
     * picker blocks earlier times because the day is the city's today.
     */
    fun infoText(timeZoneId: String?, day: Date?, hasTodayFloor: Boolean): String? =
        composeInfoText(
            hint = lang(LanguageConst.ADD_PLAN_LOCAL_TIME_HINT, LOCAL_TIME_HINT_FALLBACK),
            offsetSuffix = day?.let { CityTimeZones.gmtOffsetSuffix(timeZoneId, it) },
            pastTimesLine = if (hasTodayFloor) pastTimesUnavailableText() else null
        )

    /** The message shown when a start time today has already passed in the city. */
    fun pastTimesUnavailableText(): String =
        lang(LanguageConst.ADD_PLAN_PAST_TIMES_UNAVAILABLE, PAST_TIMES_UNAVAILABLE_FALLBACK)

    fun endTimeClearedText(): String =
        lang(LanguageConst.ADD_PLAN_END_TIME_CLEARED, END_TIME_CLEARED_FALLBACK)

    fun endTimeMustBeAfterStartText(): String =
        lang(LanguageConst.ADD_PLAN_END_TIME_BEFORE_START, END_TIME_BEFORE_START_FALLBACK)

    /** The line under the day tiles explaining why some days cannot be picked. */
    fun unavailableDaysInfoText(): String =
        lang(LanguageConst.ADD_PLAN_UNAVAILABLE_DAYS_INFO, UNAVAILABLE_DAYS_INFO_FALLBACK)

    /**
     * True when at least one of [tripDays] ("yyyy-MM-dd") is outside [availableDays] and
     * so renders grey. Null [availableDays] means no filter is applied yet. False when
     * [unavailableForTrip], since the trip-wide card already explains every grey day.
     */
    fun showsUnavailableDaysInfo(
        tripDays: List<String>,
        availableDays: Set<String>?,
        unavailableForTrip: Boolean
    ): Boolean =
        !unavailableForTrip && availableDays != null && tripDays.any { it !in availableDays }

    private fun lang(key: String, fallback: String): String =
        TRPCore.core.miscRepository.getLanguageValueForKey(key)
            .let { if (it.isBlank() || it == key) fallback else it }
}
