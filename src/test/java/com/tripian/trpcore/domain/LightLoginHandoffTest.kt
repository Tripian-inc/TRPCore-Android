package com.tripian.trpcore.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the one-shot, identity- and session-bound, time-limited splash to timeline login handoff. */
class LightLoginHandoffTest {

    private var now = 1_000L
    private val handoff = LightLoginHandoff(maxAgeMs = 30 * 60_000L) { now }

    @Test
    fun markedIdentityAndTokenAreConsumedOnceWithinMaxAge() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        now += 30 * 60_000L
        assertTrue(handoff.consume("identity-a", "token-a"))
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun handoffIsRejectedJustAfterThirtyMinutes() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        now += 30 * 60_000L + 1
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun differentIdentityIsRejectedAndClearsTheHandoff() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        assertFalse(handoff.consume("identity-b", "token-a"))
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun differentTokenIsRejectedAndClearsTheHandoff() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        assertFalse(handoff.consume("identity-a", "token-b"))
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun nullTokenOnConsumeIsRejected() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        assertFalse(handoff.consume("identity-a", null))
    }

    @Test
    fun emptyIdentityMarkIsIgnored() {
        handoff.mark("", "token-a", LONG_LIVED)
        assertFalse(handoff.consume("", "token-a"))
    }

    @Test
    fun nullTokenMarkIsIgnored() {
        handoff.mark("identity-a", null, LONG_LIVED)
        assertFalse(handoff.consume("identity-a", null))
        assertFalse(handoff.consume("identity-a", ""))
    }

    @Test
    fun emptyTokenMarkIsIgnored() {
        handoff.mark("identity-a", "", LONG_LIVED)
        assertFalse(handoff.consume("identity-a", ""))
    }

    @Test
    fun ignoredMarksDoNotReplaceAPendingHandoff() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        handoff.mark("", "token-b", LONG_LIVED)
        handoff.mark("identity-b", null, LONG_LIVED)
        handoff.mark("identity-b", "", LONG_LIVED)
        assertTrue(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun clearedHandoffIsRejected() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        handoff.clear()
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun consumeWithoutMarkIsRejected() {
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun shortLivedTokenIsAcceptedAtItsValidityAndRejectedAfter() {
        handoff.mark("identity-a", "token-a", 120)
        now += 60_000L
        assertTrue(handoff.consume("identity-a", "token-a"))

        handoff.mark("identity-a", "token-a", 120)
        now += 60_000L + 1
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun nullExpiryMarkIsIgnored() {
        handoff.mark("identity-a", "token-a", null)
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun expiryWithinTheSafetyMarginMarkIsIgnored() {
        handoff.mark("identity-a", "token-a", 60)
        assertFalse(handoff.consume("identity-a", "token-a"))
        handoff.mark("identity-a", "token-a", 30)
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun marksWithoutValidityDoNotReplaceAPendingHandoff() {
        handoff.mark("identity-a", "token-a", LONG_LIVED)
        handoff.mark("identity-b", "token-b", null)
        handoff.mark("identity-b", "token-b", 60)
        handoff.mark("identity-b", "token-b", 30)
        assertTrue(handoff.consume("identity-a", "token-a"))
    }

    @Test
    fun maxAgeStillCapsALongLivedToken() {
        handoff.mark("identity-a", "token-a", 7 * 86_400)
        now += 30 * 60_000L + 1
        assertFalse(handoff.consume("identity-a", "token-a"))
    }

    private companion object {
        const val LONG_LIVED = 86_400
    }
}
