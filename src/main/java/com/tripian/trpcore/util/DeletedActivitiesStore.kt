package com.tripian.trpcore.util

import com.tripian.one.api.timeline.model.SegmentType

/**
 * Persists, per tripHash, the activities the user deleted from the timeline so Smart
 * Recommendations exclude them. Kept apart from [RemovedFavoritesStore], which also
 * filters the Saved Plans list.
 *
 * Entries are "{baseId}" or "{baseId}_{providerId}" when the deleted item carried its own
 * provider; [ActivityIdFormat.base] and [ActivityIdFormat.matchKey] read both forms.
 */
object DeletedActivitiesStore {

    private const val KEY_PREFIX = "deleted_timeline_activities_"
    private const val SEPARATOR = ","
    private const val PROVIDER_SEPARATOR = '_'

    /** An activity a user deletion removes: its ID in any form and, when known, its own provider. */
    data class Candidate(val activityId: String?, val providerId: Int? = null)

    /** Entries deleted for [tripHash]. Empty when none or for a blank hash. */
    fun deletedEntries(preferences: Preferences, tripHash: String): Set<String> {
        if (tripHash.isBlank()) return emptySet()
        return decode(preferences.getString(KEY_PREFIX + tripHash))
    }

    /** Records [entries] (see [recordableEntries]) as deleted for [tripHash]. */
    fun addDeleted(preferences: Preferences, tripHash: String, entries: Collection<String>) {
        if (tripHash.isBlank() || entries.isEmpty()) return
        val current = deletedEntries(preferences, tripHash)
        val updated = withAdded(current, entries)
        if (updated != current) preferences.setString(KEY_PREFIX + tripHash, encode(updated))
    }

    /** Forgets [activityId] (in any ID form) for [tripHash], e.g. after the user adds it again. */
    fun removeDeleted(preferences: Preferences, tripHash: String, activityId: String?) {
        if (tripHash.isBlank()) return
        val current = deletedEntries(preferences, tripHash)
        val updated = withRemoved(current, activityId)
        if (updated != current) preferences.setString(KEY_PREFIX + tripHash, encode(updated))
    }

    fun decode(raw: String?): Set<String> =
        raw.orEmpty()
            .split(SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    fun encode(entries: Set<String>): String = entries.joinToString(SEPARATOR)

    /** Stored form of [activityId]: its base ID, plus "_[providerId]" when the provider is known. */
    fun entryFor(activityId: String?, providerId: Int?): String? {
        val baseId = ActivityIdFormat.base(activityId) ?: return null
        return if (providerId != null && providerId > 0) "$baseId$PROVIDER_SEPARATOR$providerId" else baseId
    }

    /** Provider kept in [entry], or null when the entry carries none. */
    fun providerIdOf(entry: String): Int? =
        entry.substringAfter(PROVIDER_SEPARATOR, "").toIntOrNull()?.takeIf { it > 0 }

    /** [current] plus every non-blank entry of [entries]. */
    fun withAdded(current: Set<String>, entries: Collection<String>): Set<String> =
        current + entries.filter { it.isNotBlank() }

    /** [current] without any entry that matches [activityId] in any ID form. */
    fun withRemoved(current: Set<String>, activityId: String?): Set<String> {
        val key = ActivityIdFormat.matchKey(activityId) ?: return current
        return current.filterNot { ActivityIdFormat.matchKey(it) == key }.toSet()
    }

    /** Entries the Smart Recommendations request excludes: removed favorites and deleted activities. */
    fun excludedEntries(removedFavoriteIds: Set<String>, deletedEntries: Set<String>): Set<String> =
        removedFavoriteIds + deletedEntries

    /**
     * Entries a user deletion records: none for a host booking segment ([segmentType]
     * "booked_activity"), and never a candidate matching one of [bookedMatchKeys].
     * User-added ("reserved_activity") and itinerary activities are recorded.
     */
    fun recordableEntries(
        segmentType: String?,
        candidates: Collection<Candidate>,
        bookedMatchKeys: Set<String>
    ): Set<String> {
        if (segmentType == SegmentType.BOOKED_ACTIVITY) return emptySet()
        return candidates
            .filter { ActivityIdFormat.matchKey(it.activityId)?.let { key -> key !in bookedMatchKeys } == true }
            .mapNotNull { entryFor(it.activityId, it.providerId) }
            .toSet()
    }
}
