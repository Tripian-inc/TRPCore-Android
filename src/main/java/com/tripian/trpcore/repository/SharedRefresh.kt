package com.tripian.trpcore.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Single-flight refresh keyed by a string (e.g. the request language).
 *
 * Callers asking for a key whose refresh is running share that refresh. A key whose last
 * refresh succeeded less than [freshnessMs] ago is not refreshed again unless forced; only
 * the most recently refreshed key counts as fresh. [refresh] returns true on success.
 */
internal class SharedRefresh(
    private val scope: CoroutineScope,
    private val freshnessMs: Long,
    private val clock: () -> Long,
    private val refresh: suspend (String) -> Boolean
) {

    private val running = HashMap<String, Deferred<Boolean>>()
    private var freshKey: String? = null
    private var freshAt: Long = 0L

    /**
     * Returns the running refresh for [key], an already completed `true` when [key] is fresh
     * and [force] is false, or a newly started refresh.
     */
    @Synchronized
    fun request(key: String, force: Boolean = false): Deferred<Boolean> {
        running[key]?.takeIf { it.isActive }?.let { return it }
        if (!force && isFresh(key)) return CompletableDeferred(true)
        val deferred = scope.async {
            val succeeded = refresh(key)
            if (succeeded) markFresh(key)
            succeeded
        }
        running[key] = deferred
        deferred.invokeOnCompletion { release(key, deferred) }
        return deferred
    }

    /** The refresh still running for [key], if any. */
    @Synchronized
    fun pending(key: String): Deferred<Boolean>? = running[key]?.takeIf { it.isActive }

    /** Forgets the freshness record so the next [request] refreshes again. */
    @Synchronized
    fun invalidate() {
        freshKey = null
    }

    private fun isFresh(key: String): Boolean {
        if (freshKey != key) return false
        val age = clock() - freshAt
        return age in 0 until freshnessMs
    }

    @Synchronized
    private fun markFresh(key: String) {
        freshKey = key
        freshAt = clock()
    }

    @Synchronized
    private fun release(key: String, deferred: Deferred<Boolean>) {
        if (running[key] === deferred) running.remove(key)
    }
}
