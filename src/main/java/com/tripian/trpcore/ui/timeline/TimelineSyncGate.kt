package com.tripian.trpcore.ui.timeline

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Holds user writes back while the timeline's background sync runs.
 *
 * Writes submitted through [runWhenOpen] run at once when the gate is idle; otherwise they
 * wait for [syncFinished] and then run one at a time in submission order. [dropAll] discards
 * every waiting write and closes the gate for good. Confined to the main thread.
 */
class TimelineSyncGate {

    private var openSignal = CompletableDeferred<Unit>().apply { complete(Unit) }
    private val writeLock = Mutex()
    private var queued = 0
    private var dropped = false

    /** True when the sync is not running and no write is running or waiting. */
    val isIdle: Boolean
        get() = !dropped && openSignal.isCompleted && !writeLock.isLocked && queued == 0

    /** True while a sync holds the gate closed. */
    val isSyncRunning: Boolean
        get() = !dropped && !openSignal.isCompleted

    fun syncStarted() {
        if (dropped) return
        if (openSignal.isCompleted) openSignal = CompletableDeferred()
    }

    /** Opens the gate; calling it again or without a running sync has no effect. */
    fun syncFinished() {
        openSignal.complete(Unit)
    }

    /**
     * Runs [action] once the sync has finished and every earlier write has completed.
     *
     * @return false when the gate was dropped before [action] could run.
     */
    suspend fun runWhenOpen(action: suspend () -> Unit): Boolean {
        if (dropped) return false
        queued++
        try {
            return writeLock.withLock {
                while (!dropped && !openSignal.isCompleted) {
                    openSignal.await()
                }
                if (dropped) return@withLock false
                action()
                true
            }
        } finally {
            queued--
        }
    }

    /** Discards every waiting write; later submissions are dropped as well. */
    fun dropAll() {
        dropped = true
        openSignal.complete(Unit)
    }
}
