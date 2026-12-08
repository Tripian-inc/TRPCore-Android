package com.tripian.trpcore.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the one-shot, identity-bound, time-limited splash to timeline login handoff. */
class LightLoginHandoffTest {

    private var now = 1_000L
    private val handoff = LightLoginHandoff(maxAgeMs = 500L) { now }

    @Test
    fun markedIdentityIsConsumedOnceWithinMaxAge() {
        handoff.mark("user-a")
        now += 500
        assertTrue(handoff.consume("user-a"))
        assertFalse(handoff.consume("user-a"))
    }

    @Test
    fun differentIdentityIsRejectedAndClearsTheHandoff() {
        handoff.mark("user-a")
        assertFalse(handoff.consume("user-b"))
        assertFalse(handoff.consume("user-a"))
    }

    @Test
    fun emptyIdentityMarkIsIgnored() {
        handoff.mark("")
        assertFalse(handoff.consume(""))
    }

    @Test
    fun emptyMarkDoesNotReplaceAPendingHandoff() {
        handoff.mark("user-a")
        handoff.mark("")
        assertTrue(handoff.consume("user-a"))
    }

    @Test
    fun expiredHandoffIsRejected() {
        handoff.mark("user-a")
        now += 501
        assertFalse(handoff.consume("user-a"))
    }

    @Test
    fun clearedHandoffIsRejected() {
        handoff.mark("user-a")
        handoff.clear()
        assertFalse(handoff.consume("user-a"))
    }

    @Test
    fun consumeWithoutMarkIsRejected() {
        assertFalse(handoff.consume("user-a"))
    }
}
