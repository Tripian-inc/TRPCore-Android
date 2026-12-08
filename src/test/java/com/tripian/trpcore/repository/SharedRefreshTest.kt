package com.tripian.trpcore.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins single-flight sharing, the freshness window, forcing and invalidation of [SharedRefresh]. */
@OptIn(ExperimentalCoroutinesApi::class)
class SharedRefreshTest {

    private var now = 0L
    private var calls = 0
    private var result = true
    private var gate: CompletableDeferred<Unit>? = null

    private fun TestScope.refresher() = SharedRefresh(
        scope = this,
        freshnessMs = 1_000L,
        clock = { now }
    ) {
        calls++
        gate?.await()
        result
    }

    @Test
    fun concurrentRequestsForTheSameKeyShareOneRefresh() = runTest(StandardTestDispatcher()) {
        gate = CompletableDeferred()
        val shared = refresher()
        val first = shared.request("en")
        val second = shared.request("en")
        runCurrent()
        gate!!.complete(Unit)
        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(1, calls)
    }

    @Test
    fun freshKeyIsCompletedWithoutRefreshing() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        assertTrue(shared.request("en").await())
        val again = shared.request("en")
        assertTrue(again.isCompleted)
        assertTrue(again.await())
        assertEquals(1, calls)
    }

    @Test
    fun refreshesAgainAfterTheFreshnessWindow() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        shared.request("en").await()
        now += 1_000
        shared.request("en").await()
        assertEquals(2, calls)
    }

    @Test
    fun failedRefreshIsNotMarkedFresh() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        result = false
        assertFalse(shared.request("en").await())
        result = true
        assertTrue(shared.request("en").await())
        assertEquals(2, calls)
    }

    @Test
    fun forceBypassesFreshness() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        shared.request("en").await()
        shared.request("en", force = true).await()
        assertEquals(2, calls)
    }

    @Test
    fun forceJoinsARunningRefresh() = runTest(StandardTestDispatcher()) {
        gate = CompletableDeferred()
        val shared = refresher()
        val first = shared.request("en")
        runCurrent()
        val forced = shared.request("en", force = true)
        gate!!.complete(Unit)
        forced.await()
        first.await()
        assertEquals(1, calls)
    }

    @Test
    fun invalidateForcesTheNextRefresh() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        shared.request("en").await()
        shared.invalidate()
        shared.request("en").await()
        assertEquals(2, calls)
    }

    @Test
    fun differentKeyRefreshesEvenWhenAnotherKeyIsFresh() = runTest(StandardTestDispatcher()) {
        val shared = refresher()
        shared.request("en").await()
        shared.request("tr").await()
        assertEquals(2, calls)
    }

    @Test
    fun pendingReturnsTheRunningRefreshAndNullAfterwards() = runTest(StandardTestDispatcher()) {
        gate = CompletableDeferred()
        val shared = refresher()
        assertNull(shared.pending("en"))
        val running = shared.request("en")
        runCurrent()
        assertNotNull(shared.pending("en"))
        gate!!.complete(Unit)
        running.await()
        runCurrent()
        assertNull(shared.pending("en"))
    }
}
