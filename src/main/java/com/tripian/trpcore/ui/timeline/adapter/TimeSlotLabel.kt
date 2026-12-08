package com.tripian.trpcore.ui.timeline.adapter

import com.tripian.trpcore.util.LanguageConst
import com.tripian.trpcore.util.TimeSpanRule
import java.text.DateFormat
import java.util.Date

/**
 * Chooses the time text of timeline and map cards. Items whose time is not assigned yet
 * (reserved flexible activities and booked activities the host has not timed) show the
 * translated "Flexible" label; [translate] resolves a language key.
 */
internal object TimeSlotLabel {

    const val FLEXIBLE_FALLBACK = "Flexible"

    /** Translated "Flexible" label, or [FLEXIBLE_FALLBACK] when the key has no translation. */
    fun flexible(translate: (String) -> String): String {
        val key = LanguageConst.TIMELINE_FLEXIBLE_SHORT
        val value = translate(key)
        return if (value.isBlank() || value == key) FLEXIBLE_FALLBACK else value
    }

    /** Time text of a booked activity card, or null when the card shows no time. */
    fun bookedActivity(
        isTimePending: Boolean,
        start: Date?,
        end: Date?,
        format: DateFormat,
        translate: (String) -> String
    ): String? = when {
        isTimePending -> flexible(translate)
        start != null -> TimeSpanRule.label(start, end, format)
        else -> null
    }

    /** Time text of a map bottom card, or null when the card shows no time. */
    fun mapCard(item: MapBottomItem, translate: (String) -> String): String? = when {
        item.isFlexible || item.isTimePending -> flexible(translate)
        !item.time.isNullOrEmpty() -> item.time
        else -> null
    }
}
