package com.tripian.trpcore.ui.timeline

/**
 * Decides when the timeline list must scroll back to its conflict band so a due band is
 * never left above the viewport. A band is revealed when it appears, when the displayed day
 * changes while it is shown, or when an item that was not conflicting starts to conflict;
 * conflicts that are only retimed or resolved do not reveal. The decision is held as a
 * one-shot until the screen consumes it.
 */
class ConflictBandReveal {

    private var shownDayKey: String? = null
    private var shownBandConflictIds: Set<String>? = null
    private var pending = false
    private var forced = false

    /**
     * Records a list published for [dayKey].
     *
     * @param bandConflictIds ids of the day's conflicting items when the list starts with
     *   the band, null when no band is shown.
     */
    fun onPublished(dayKey: String, bandConflictIds: Set<String>?) {
        val reveal = shouldReveal(shownDayKey, shownBandConflictIds, dayKey, bandConflictIds) ||
            (forced && bandConflictIds != null)
        pending = reveal || (pending && bandConflictIds != null)
        shownDayKey = dayKey
        shownBandConflictIds = bandConflictIds
    }

    /** Runs [block] with every list it publishes revealing its band, changed or not. */
    inline fun <T> withForcedReveal(block: () -> T): T {
        setForced(true)
        try {
            return block()
        } finally {
            setForced(false)
        }
    }

    @PublishedApi
    internal fun setForced(value: Boolean) {
        forced = value
    }

    /** True once after a publish that requires the band to be scrolled into view. */
    fun consume(): Boolean {
        val result = pending
        pending = false
        return result
    }

    companion object {

        /**
         * True when a band is shown for [dayKey] and it is newly shown, the day changed, or
         * [bandConflictIds] holds an item id [previousBandConflictIds] did not.
         */
        fun shouldReveal(
            previousDayKey: String?,
            previousBandConflictIds: Set<String>?,
            dayKey: String,
            bandConflictIds: Set<String>?
        ): Boolean = bandConflictIds != null &&
            (previousDayKey != dayKey ||
                previousBandConflictIds == null ||
                !previousBandConflictIds.containsAll(bandConflictIds))
    }
}
