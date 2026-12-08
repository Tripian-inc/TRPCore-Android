package com.tripian.trpcore.ui.timeline

import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem

/**
 * Per-day, in-memory dismissal state of the timeline conflict banner. A dismissal holds the
 * ids of the items conflicting when it was made: it stays in force while the day's
 * conflicting items are a subset of them, so retiming or resolving a conflict keeps the
 * banner hidden, and only an item outside that set brings it back. The record is dropped
 * when the day has no conflicts left.
 */
class ConflictBannerDismissals {

    private val dismissedConflictIds = mutableMapOf<String, Set<String>>()

    /**
     * @param dayKey the day as "yyyy-MM-dd".
     * @param conflictIds ids of the day's conflicting items, see [conflictIdsOf].
     */
    fun shouldShow(dayKey: String, conflictIds: Set<String>): Boolean {
        if (conflictIds.isEmpty()) {
            dismissedConflictIds.remove(dayKey)
            return false
        }
        val dismissed = dismissedConflictIds[dayKey] ?: return true
        return !dismissed.containsAll(conflictIds)
    }

    fun dismiss(dayKey: String, conflictIds: Set<String>) {
        if (conflictIds.isEmpty()) {
            dismissedConflictIds.remove(dayKey)
        } else {
            dismissedConflictIds[dayKey] = conflictIds
        }
    }

    companion object {

        /**
         * Ids of every conflicting item in [items], taken from the item itself
         * ("booked:<bookingId|activityId|title>", "step:<stepId>"); times are not part of an
         * id, so a retimed item keeps its id. When several items of [items] share an id,
         * each gets "#<n>" by its position among them in the whole list, conflicting or not.
         *
         * @param items all of the day's items, conflict-stamped.
         */
        fun conflictIdsOf(items: List<TimelineDisplayItem>): Set<String> {
            val entries = items.flatMap(::idEntriesOf)
            val occurrences = entries.groupingBy { it.baseId }.eachCount()
            val ordinals = mutableMapOf<String, Int>()
            return entries.mapNotNull { entry ->
                val ordinal = ordinals.getOrDefault(entry.baseId, 0)
                ordinals[entry.baseId] = ordinal + 1
                when {
                    !entry.isConflicting -> null
                    occurrences.getValue(entry.baseId) > 1 -> "${entry.baseId}#$ordinal"
                    else -> entry.baseId
                }
            }.toSet()
        }

        private class IdEntry(val baseId: String, val isConflicting: Boolean)

        private fun idEntriesOf(item: TimelineDisplayItem): List<IdEntry> = when (item) {
            is TimelineDisplayItem.BookedActivity -> {
                val data = item.segment.additionalData
                listOf(IdEntry(bookedId(data?.bookingId ?: data?.activityId ?: item.title), item.hasConflict))
            }
            is TimelineDisplayItem.ManualPoi -> listOf(IdEntry(stepId(item.step.id), item.hasConflict))
            is TimelineDisplayItem.PlanStep -> listOf(IdEntry(stepId(item.step.id), item.hasConflict))
            is TimelineDisplayItem.Recommendations -> {
                val stepIds = item.steps.map { it.id }
                stepIds.map { IdEntry(stepId(it), it in item.conflictingStepIds) } +
                    item.conflictingStepIds.filterNot { it in stepIds }.map { IdEntry(stepId(it), true) }
            }
            else -> emptyList()
        }

        private fun bookedId(id: Any?): String = "booked:$id"

        private fun stepId(id: Any?): String = "step:$id"
    }
}
