package com.tripian.trpcore.ui.timeline.addplan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** What a confirmed manual add does next. */
sealed interface AddPlanConfirmDecision {

    /** No schedule issue: the plan is added right away. */
    object Add : AddPlanConfirmDecision

    /** A schedule issue: the user is asked with [message], the inline card's text, before adding. */
    data class Confirm(val message: String) : AddPlanConfirmDecision

    /** The confirmed selection is no longer current or the sheet is gone: neither a dialog nor an add follows. */
    object Dropped : AddPlanConfirmDecision

    companion object {
        /** [Confirm] for a non-blank card text, [Add] otherwise. */
        fun from(text: String?): AddPlanConfirmDecision =
            text?.takeIf { it.isNotBlank() }?.let(::Confirm) ?: Add
    }
}

/**
 * Confirm step of a manual add. A [request] settles the schedule warning through
 * [settledText] and hands one [AddPlanConfirmDecision] over; further requests are ignored
 * until the check is done and, for [AddPlanConfirmDecision.Confirm], until the user's answer
 * is passed to [release]. A failing [settledText] counts as no issue. A result whose
 * selection is no longer current is delivered as [AddPlanConfirmDecision.Dropped].
 */
class AddPlanConfirmGate(
    private val scope: CoroutineScope,
    private val settledText: suspend () -> String?
) {

    private enum class State { IDLE, RESOLVING, AWAITING_ANSWER }

    private var state = State.IDLE
    private var resolving: Job? = null

    /** True when no request is being resolved or waiting for the user's answer. */
    val isIdle: Boolean get() = state == State.IDLE

    /**
     * Starts a confirmation unless one is already running. [onPending] is called when the
     * warning is not settled yet and the decision has to wait; [onDecision] gets the result.
     * [isCurrent] is checked once the warning is settled; false turns the result into
     * [AddPlanConfirmDecision.Dropped] and frees the gate.
     *
     * @return false when the request was ignored.
     */
    fun request(
        isCurrent: () -> Boolean = { true },
        onPending: () -> Unit,
        onDecision: (AddPlanConfirmDecision) -> Unit
    ): Boolean {
        if (state != State.IDLE) return false
        state = State.RESOLVING
        resolving = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val text = try {
                settledText()
            } catch (e: CancellationException) {
                ensureActive()
                null
            } catch (e: Exception) {
                null
            }
            val decision = if (isCurrent()) AddPlanConfirmDecision.from(text) else AddPlanConfirmDecision.Dropped
            state = if (decision is AddPlanConfirmDecision.Confirm) State.AWAITING_ANSWER else State.IDLE
            resolving = null
            onDecision(decision)
        }
        if (state == State.RESOLVING) onPending()
        return true
    }

    /**
     * Ends the wait for the user's answer to a [AddPlanConfirmDecision.Confirm].
     *
     * @return true only for the first answer, so a single add follows "add anyway".
     */
    fun release(): Boolean {
        if (state != State.AWAITING_ANSWER) return false
        state = State.IDLE
        return true
    }

    /** Drops a running request and any pending answer, e.g. when a sheet session starts or ends. */
    fun reset() {
        resolving?.cancel()
        resolving = null
        state = State.IDLE
    }
}
