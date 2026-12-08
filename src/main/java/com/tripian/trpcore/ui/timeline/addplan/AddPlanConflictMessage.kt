package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.util.LanguageConst

/**
 * Builds the inline add-time schedule warning. [text]'s lookup returns the backend value
 * for a key, or the key itself when it is missing; the English defaults fill in that case.
 * Positional `%1$@`-style placeholders are filled as plain text and unknown markers stay as
 * they are; plan titles go in last so a title containing a placeholder is never expanded.
 */
object AddPlanConflictMessage {

    const val OVERLAP_SINGLE_FALLBACK = "This time overlaps with %1\$@."
    const val OVERLAP_MULTIPLE_FALLBACK = "This time overlaps with %1\$@ plans on this day."
    const val TRAVEL_FROM_PREVIOUS_FALLBACK =
        "It takes about %1\$@ min to get here from %2\$@, but there are only %3\$@ min between them."
    const val TRAVEL_TO_NEXT_FALLBACK =
        "It takes about %1\$@ min to get to %2\$@ from here, but there are only %3\$@ min between them."

    const val DIALOG_TITLE_FALLBACK = "Time overlap"
    const val ADD_ANYWAY_FALLBACK = "Add anyway"
    const val CHANGE_TIME_FALLBACK = "Change Time"

    private const val FIRST = "%1\$@"
    private const val SECOND = "%2\$@"
    private const val THIRD = "%3\$@"

    /** Title and button labels of the dialog that asks before adding a plan with a schedule issue. */
    data class DialogLabels(val title: String, val addAnyway: String, val changeTime: String)

    fun dialogLabels(lookup: (String) -> String): DialogLabels = DialogLabels(
        title = localized(lookup, LanguageConst.TIME_OVERLAP, DIALOG_TITLE_FALLBACK),
        addAnyway = localized(lookup, LanguageConst.ADD_PLAN_CONFLICT_ADD_ANYWAY, ADD_ANYWAY_FALLBACK),
        changeTime = localized(lookup, LanguageConst.CHANGE_TIME, CHANGE_TIME_FALLBACK)
    )

    /**
     * The warning's sentences joined by a single space: the overlap sentence when the
     * candidate overlaps a plan, otherwise the travel sentences. Null when there is nothing to show.
     */
    fun text(warning: AddPlanScheduleWarning, lookup: (String) -> String): String? {
        fun template(key: String, fallback: String): String = localized(lookup, key, fallback)

        val sentences = mutableListOf<String>()
        when {
            warning.conflicts.size > 1 -> sentences += template(
                LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_MULTIPLE,
                OVERLAP_MULTIPLE_FALLBACK
            ).replace(FIRST, warning.conflicts.size.toString())

            warning.conflicts.size == 1 -> sentences += template(
                LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_SINGLE,
                OVERLAP_SINGLE_FALLBACK
            ).replace(FIRST, warning.conflicts.first().title)

            else -> {
                warning.fromPrevious?.let { shortfall ->
                    sentences += template(
                        LanguageConst.ADD_PLAN_CONFLICT_TRAVEL_FROM_PREVIOUS,
                        TRAVEL_FROM_PREVIOUS_FALLBACK
                    )
                        .replace(FIRST, shortfall.travelMinutes.toString())
                        .replace(THIRD, shortfall.gapMinutes.toString())
                        .replace(SECOND, shortfall.slot.title)
                }
                warning.toNext?.let { shortfall ->
                    sentences += template(LanguageConst.ADD_PLAN_CONFLICT_TRAVEL_TO_NEXT, TRAVEL_TO_NEXT_FALLBACK)
                        .replace(FIRST, shortfall.travelMinutes.toString())
                        .replace(THIRD, shortfall.gapMinutes.toString())
                        .replace(SECOND, shortfall.slot.title)
                }
            }
        }
        return sentences.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun localized(lookup: (String) -> String, key: String, fallback: String): String =
        lookup(key).takeIf { it.isNotBlank() && it != key } ?: fallback
}
