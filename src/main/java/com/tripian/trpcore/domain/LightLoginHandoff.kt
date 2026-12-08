package com.tripian.trpcore.domain

/**
 * Hands a successful splash light login over to the timeline the splash opens next, so the
 * timeline does not log the same identity in a second time.
 *
 * A handoff is consumed at most once, only for the identity and session token it was marked
 * with and only while it is valid: within [maxAgeMs] of being marked and a safety margin before
 * the token expires. Any other request logs in as usual. The session token is kept in memory only.
 */
internal class LightLoginHandoff(
    private val maxAgeMs: Long,
    private val clock: () -> Long
) {

    private var identity: String? = null
    private var sessionToken: String? = null
    private var markedAt = 0L
    private var validForMs = 0L

    /**
     * Records a successful login for [identity] that returned [sessionToken], valid for
     * [expiresInSeconds]. Ignored when the identity or token is empty, or when the token
     * leaves no validity after the safety margin.
     */
    @Synchronized
    fun mark(identity: String, sessionToken: String?, expiresInSeconds: Int?) {
        if (identity.isEmpty() || sessionToken.isNullOrEmpty() || expiresInSeconds == null) return
        val validFor = minOf(maxAgeMs, expiresInSeconds * 1_000L - TOKEN_EXPIRY_MARGIN_MS)
        if (validFor <= 0) return
        this.identity = identity
        this.sessionToken = sessionToken
        markedAt = clock()
        validForMs = validFor
    }

    /**
     * @return true when a handoff for [identity] with the same [sessionToken] was pending and is
     * still valid; clears it either way.
     */
    @Synchronized
    fun consume(identity: String, sessionToken: String?): Boolean {
        val pendingIdentity = this.identity
        val pendingToken = this.sessionToken
        clear()
        if (pendingIdentity.isNullOrEmpty() || pendingIdentity != identity) return false
        if (pendingToken.isNullOrEmpty() || pendingToken != sessionToken) return false
        return clock() - markedAt in 0..validForMs
    }

    @Synchronized
    fun clear() {
        identity = null
        sessionToken = null
    }

    companion object {
        private const val MAX_AGE_MS = 30 * 60_000L
        private const val TOKEN_EXPIRY_MARGIN_MS = 60_000L

        /** Process-wide handoff shared by the splash and the timeline. */
        val shared = LightLoginHandoff(MAX_AGE_MS) { System.nanoTime() / 1_000_000 }
    }
}
