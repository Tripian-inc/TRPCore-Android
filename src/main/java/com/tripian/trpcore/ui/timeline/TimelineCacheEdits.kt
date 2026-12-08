package com.tripian.trpcore.ui.timeline

/**
 * Copy-based edits for the cached timeline lists, safe for any [List] implementation
 * (including the read-only lists Kotlin and Gson may produce).
 */
internal object TimelineCacheEdits {

    /** A copy of [list] without the item at [index], or null when [index] is out of range. */
    fun <T> withoutIndex(list: List<T>, index: Int): List<T>? {
        if (index !in list.indices) return null
        return list.toMutableList().apply { removeAt(index) }
    }

    /** A copy of [list] without the items matching [predicate], or null when none match. */
    fun <T> withoutMatching(list: List<T>, predicate: (T) -> Boolean): List<T>? {
        val updated = list.filterNot(predicate)
        return if (updated.size == list.size) null else updated
    }
}
