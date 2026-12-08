package com.tripian.trpcore.domain

/**
 * Hands a successful splash light login over to the timeline the splash opens next, so the
 * timeline does not log the same identity in a second time.
 *
 * A handoff is consumed at most once, only for the identity it was marked with and only within
 * [maxAgeMs] of being marked; any other request logs in as usual.
 */
internal class LightLoginHandoff(
    private val maxAgeMs: Long,
    private val clock: () -> Long
) {

    private var identity: String? = null
    private var markedAt = 0L

    /** Records a successful login for [identity]; an empty identity is ignored. */
    @Synchronized
    fun mark(identity: String) {
        if (identity.isEmpty()) return
        this.identity = identity
        markedAt = clock()
    }

    /** @return true when a handoff for [identity] was pending and is still valid; clears it either way. */
    @Synchronized
    fun consume(identity: String): Boolean {
        val pending = this.identity
        this.identity = null
        if (pending.isNullOrEmpty() || pending != identity) return false
        return clock() - markedAt in 0..maxAgeMs
    }

    @Synchronized
    fun clear() {
        identity = null
    }

    companion object {
        private const val MAX_AGE_MS = 60_000L

        /** Process-wide handoff shared by the splash and the timeline. */
        val shared = LightLoginHandoff(MAX_AGE_MS) { System.nanoTime() / 1_000_000 }
    }
}
