package com.tripian.trpcore.util

import android.os.SystemClock
import android.util.Log
import com.tripian.trpcore.BuildConfig

/**
 * Debug-only SDK opening timeline logged under the `TRPPerf` tag. Each step is logged once per
 * opening with only its name and the milliseconds elapsed since [start]; release builds log nothing.
 */
internal object TRPPerf {

    const val SDK_START = "sdk_start"
    const val SPLASH_CREATED = "splash_created"
    const val LOADER_SHOWN = "loader_shown"
    const val ITINERARY_READY = "itinerary_ready"
    const val TIMELINE_CREATED = "timeline_created"
    const val TIMELINE_FIRST_DRAW = "timeline_first_draw"
    const val LOADER_HIDDEN = "loader_hidden"

    private const val TAG = "TRPPerf"
    private var startedAt = -1L
    private val loggedSteps = HashSet<String>()

    /** Starts a new opening and logs [SDK_START]. */
    @Synchronized
    fun start() {
        if (!BuildConfig.DEBUG) return
        startedAt = SystemClock.elapsedRealtime()
        loggedSteps.clear()
        mark(SDK_START)
    }

    @Synchronized
    fun mark(step: String) {
        if (!BuildConfig.DEBUG || startedAt < 0 || !loggedSteps.add(step)) return
        Log.d(TAG, "$step ${SystemClock.elapsedRealtime() - startedAt}ms")
    }

    /** Logs [LOADER_HIDDEN] once the timeline has drawn its first frame. */
    @Synchronized
    fun markLoaderHidden() {
        if (TIMELINE_FIRST_DRAW in loggedSteps) mark(LOADER_HIDDEN)
    }
}
