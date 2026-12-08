package com.tripian.trpcore.ui.timeline.poilisting

import com.tripian.trpcore.util.LanguageConst

/**
 * Result counter of the place listings: "1 place", "281 places".
 */
object PlaceCountLabel {

    const val PLACE_FALLBACK = "place"
    const val PLACES_FALLBACK = "places"

    /** Language key of the unit label for [count]: singular only for exactly one result. */
    fun labelKey(count: Int): String =
        if (count == 1) LanguageConst.ADD_PLAN_PLACE else LanguageConst.ADD_PLAN_PLACES

    /** Fallback unit label for [count] when the translation is missing. */
    fun fallback(count: Int): String = if (count == 1) PLACE_FALLBACK else PLACES_FALLBACK

    /** "[count] [unit]", where [unit] is the localized label from [labelKey]. */
    fun format(count: Int, unit: String): String = "$count $unit"
}
