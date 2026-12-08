package com.tripian.trpcore.ui.timeline

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the write-gating contract of [TimelineSyncGate]. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineSyncGateTest {

    private val gate = TimelineSyncGate()

    @Test
    fun `test action runs at once when the gate is idle`() = runTest {
        var ran = false

        val result = gate.runWhenOpen { ran = true }

        assertTrue(result)
        assertTrue(ran)
    }

    @Test
    fun `test action waits while the sync runs and runs after syncFinished`() = runTest(StandardTestDispatcher()) {
        gate.syncStarted()
        var ran = false
        var result: Boolean? = null
        launch { result = gate.runWhenOpen { ran = true } }

        runCurrent()
        assertFalse(ran)
        assertEquals(null, result)

        gate.syncFinished()
        runCurrent()

        assertTrue(ran)
        assertEquals(true, result)
    }

    @Test
    fun `test several waiters run in submission order`() = runTest(StandardTestDispatcher()) {
        gate.syncStarted()
        val order = mutableListOf<Int>()
        (1..4).forEach { n ->
            launch { gate.runWhenOpen { order.add(n) } }
            runCurrent()
        }

        gate.syncFinished()
        advanceUntilIdle()

        assertEquals(listOf(1, 2, 3, 4), order)
    }

    @Test
    fun `test second waiter does not start before the first suspending action finishes`() = runTest(StandardTestDispatcher()) {
        gate.syncStarted()
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        launch {
            gate.runWhenOpen {
                events.add("first-start")
                release.await()
                events.add("first-end")
            }
        }
        runCurrent()
        launch { gate.runWhenOpen { events.add("second-start") } }
        runCurrent()

        gate.syncFinished()
        runCurrent()
        assertEquals(listOf("first-start"), events)

        release.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("first-start", "first-end", "second-start"), events)
    }

    @Test
    fun `test dropAll drops waiting actions and later submissions`() = runTest(StandardTestDispatcher()) {
        gate.syncStarted()
        var ran = false
        var waitingResult: Boolean? = null
        launch { waitingResult = gate.runWhenOpen { ran = true } }
        runCurrent()

        gate.dropAll()
        runCurrent()
        val later = gate.runWhenOpen { ran = true }

        assertEquals(false, waitingResult)
        assertFalse(later)
        assertFalse(ran)
    }

    @Test
    fun `test syncFinished twice and without a sync is harmless`() = runTest {
        gate.syncFinished()
        assertTrue(gate.isIdle)

        gate.syncStarted()
        gate.syncFinished()
        gate.syncFinished()

        assertTrue(gate.isIdle)
        assertTrue(gate.runWhenOpen { })
    }

    @Test
    fun `test isIdle and isSyncRunning follow the sync lifecycle`() {
        assertTrue(gate.isIdle)
        assertFalse(gate.isSyncRunning)

        gate.syncStarted()
        assertFalse(gate.isIdle)
        assertTrue(gate.isSyncRunning)

        gate.syncFinished()
        assertTrue(gate.isIdle)
        assertFalse(gate.isSyncRunning)
    }

    @Test
    fun `test gate is not idle while a write is running`() = runTest(StandardTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        launch { gate.runWhenOpen { release.await() } }
        runCurrent()

        assertFalse(gate.isIdle)
        assertFalse(gate.isSyncRunning)

        release.complete(Unit)
        runCurrent()

        assertTrue(gate.isIdle)
    }

    @Test
    fun `test syncStarted after dropAll stays dropped`() = runTest {
        gate.dropAll()

        gate.syncStarted()

        assertFalse(gate.isSyncRunning)
        assertFalse(gate.runWhenOpen { })
    }
}
