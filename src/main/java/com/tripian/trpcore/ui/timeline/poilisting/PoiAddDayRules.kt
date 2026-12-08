package com.tripian.trpcore.ui.timeline.poilisting

import com.tripian.trpcore.ui.timeline.activity.resolveAddedDayIndex
import com.tripian.trpcore.util.CityTimeZones
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Inline message of the add-mode time sheet, highest priority first. */
internal enum class PoiAddInlineKind { DUPLICATE, PAST_TIME, CONFLICT, NONE }

/**
 * What the add-mode time sheet shows above Confirm: one [text] at most, and whether
 * Confirm stays disabled because of it. A conflict never blocks Confirm; the confirm
 * gate asks the user instead.
 */
internal data class PoiAddInlineState(
    val kind: PoiAddInlineKind,
    val text: String?,
    val blocksConfirm: Boolean
) {
    companion object {
        val NONE = PoiAddInlineState(PoiAddInlineKind.NONE, null, false)
    }
}

/** Start-picker bounds of a plan day: [minTime] null means no floor. */
internal data class PoiAddDayTimes(val minTime: String?, val defaultStartTime: String)

/** Day rules of the add-mode time sheet of the place listing. */
internal object PoiAddDayRules {

    /** "yyyy-MM-dd" key of [day], the key the planned-ids and time-slot maps use. */
    fun dayKey(day: Date): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(day)

    /** The inline message by priority: duplicate, then past start, then conflict. */
    fun inlineState(
        isDuplicate: Boolean,
        isStartInPast: Boolean,
        conflictText: String?,
        duplicateText: String,
        pastTimeText: String
    ): PoiAddInlineState = when {
        isDuplicate -> PoiAddInlineState(PoiAddInlineKind.DUPLICATE, duplicateText, true)
        isStartInPast -> PoiAddInlineState(PoiAddInlineKind.PAST_TIME, pastTimeText, true)
        !conflictText.isNullOrBlank() -> PoiAddInlineState(PoiAddInlineKind.CONFLICT, conflictText, false)
        else -> PoiAddInlineState.NONE
    }

    /** True when [poiId] is already planned on [day]. */
    fun isDuplicate(poiId: String?, day: Date?, plannedIdsByDay: Map<String, List<String>>): Boolean {
        poiId ?: return false
        day ?: return false
        return poiId in plannedIdsByDay[dayKey(day)].orEmpty()
    }

    /**
     * Picker bounds of [day] in [timeZoneId]: the city's today floors at the existing
     * rounded "now" slot, any other day has no floor.
     */
    fun dayTimes(day: Date, timeZoneId: String?): PoiAddDayTimes = PoiAddDayTimes(
        minTime = CityTimeZones.minSelectableTimeRounded(day, timeZoneId),
        defaultStartTime = CityTimeZones.defaultStartTime(day, timeZoneId)
    )

    /** Index of [day] in [days] matched by calendar day, or -1 when it is not listed. */
    fun indexOfDay(days: List<Date>, day: Date?): Int {
        day ?: return -1
        val key = dayKey(day)
        return days.indexOfFirst { dayKey(it) == key }
    }

    /** Timeline day index to return to after an add on [targetDay]; [fallback] when it is not a trip day. */
    fun returnDayIndex(availableDays: List<Date>, targetDay: Date, fallback: Int): Int =
        resolveAddedDayIndex(availableDays, targetDay, fallback)
}
