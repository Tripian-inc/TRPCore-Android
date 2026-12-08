package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalCoroutinesApi::class)
class AddPlanConfirmGateTest {

    private val decisions = mutableListOf<AddPlanConfirmDecision>()
    private var pendingCalls = 0

    private fun AddPlanConfirmGate.ask(): Boolean =
        request(onPending = { pendingCalls++ }, onDecision = { decisions += it })

    private fun TestScope.gate(text: suspend () -> String?) = AddPlanConfirmGate(this, text)

    @Test
    fun settledIssueConfirmsSynchronouslyWithoutPending() = runTest(StandardTestDispatcher()) {
        val g = gate { "overlap" }
        assertTrue(g.ask())
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Confirm("overlap")), decisions)
        assertEquals(0, pendingCalls)
        assertFalse(g.isIdle)
    }

    @Test
    fun nullTextAddsAndReturnsToIdle() = runTest(StandardTestDispatcher()) {
        val g = gate { null }
        g.ask()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertEquals(0, pendingCalls)
        assertTrue(g.isIdle)
    }

    @Test
    fun blankTextAdds() = runTest(StandardTestDispatcher()) {
        val g = gate { "  " }
        g.ask()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertTrue(g.isIdle)
    }

    @Test
    fun pendingEvaluationCallsOnPendingThenConfirms() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        val g = gate { result.await() }
        g.ask()
        assertEquals(1, pendingCalls)
        assertTrue(decisions.isEmpty())
        result.complete("travel")
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Confirm("travel")), decisions)
    }

    @Test
    fun failingEvaluationAdds() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        val g = gate { result.await() }
        g.ask()
        result.completeExceptionally(IllegalStateException("boom"))
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertTrue(g.isIdle)
    }

    @Test
    fun throwingSettledTextAddsSynchronously() = runTest(StandardTestDispatcher()) {
        val g = gate { throw IllegalStateException("boom") }
        g.ask()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertEquals(0, pendingCalls)
    }

    @Test
    fun timeoutCancellationWhileScopeActiveAdds() = runTest(StandardTestDispatcher()) {
        val g = gate {
            delay(10)
            throw CancellationException("timeout")
        }
        g.ask()
        advanceTimeBy(20)
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertTrue(g.isIdle)
    }

    @Test
    fun secondRequestWhileResolvingIsIgnored() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        val g = gate { result.await() }
        assertTrue(g.ask())
        assertFalse(g.ask())
        result.complete("x")
        runCurrent()
        assertEquals(1, decisions.size)
        assertEquals(1, pendingCalls)
    }

    @Test
    fun secondRequestWhileAwaitingAnswerIsIgnored() = runTest(StandardTestDispatcher()) {
        val g = gate { "x" }
        g.ask()
        assertFalse(g.ask())
        runCurrent()
        assertEquals(1, decisions.size)
    }

    @Test
    fun reconfirmAfterReleaseDecidesAgain() = runTest(StandardTestDispatcher()) {
        val g = gate { "x" }
        g.ask()
        assertTrue(g.release())
        assertTrue(g.isIdle)
        assertTrue(g.ask())
        assertEquals(2, decisions.size)
    }

    @Test
    fun secondReleaseReturnsFalse() = runTest(StandardTestDispatcher()) {
        val g = gate { "x" }
        g.ask()
        assertTrue(g.release())
        assertFalse(g.release())
    }

    @Test
    fun releaseWithoutConfirmReturnsFalse() = runTest(StandardTestDispatcher()) {
        val g = gate { null }
        g.ask()
        assertFalse(g.release())
    }

    @Test
    fun resetWhileResolvingDeliversNoDecision() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        val g = gate { result.await() }
        g.ask()
        g.reset()
        assertTrue(g.isIdle)
        result.complete("x")
        runCurrent()
        assertTrue(decisions.isEmpty())
        assertTrue(g.isIdle)
    }

    @Test
    fun resetWhileAwaitingAnswerReturnsToIdle() = runTest(StandardTestDispatcher()) {
        val g = gate { "x" }
        g.ask()
        g.reset()
        assertTrue(g.isIdle)
        assertFalse(g.release())
    }

    private fun AddPlanConfirmGate.askWith(isCurrent: () -> Boolean): Boolean =
        request(isCurrent = isCurrent, onPending = { pendingCalls++ }, onDecision = { decisions += it })

    @Test
    fun selectionChangedWhilePendingWithIssueTextIsDroppedAndGateReusable() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        var texts = 0
        val g = gate { if (texts++ == 0) result.await() else "second" }
        var current = true
        g.askWith { current }
        assertEquals(1, pendingCalls)
        current = false
        result.complete("overlap")
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Dropped), decisions)
        assertTrue(g.isIdle)
        assertFalse(g.release())
        assertTrue(g.ask())
        assertEquals(AddPlanConfirmDecision.Confirm("second"), decisions.last())
        assertEquals(2, decisions.size)
    }

    @Test
    fun selectionChangedWhilePendingWithNoIssueIsDroppedNotAdded() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        val g = gate { result.await() }
        var current = true
        g.askWith { current }
        current = false
        result.complete(null)
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Dropped), decisions)
        assertFalse(decisions.contains(AddPlanConfirmDecision.Add))
        assertTrue(g.isIdle)
    }

    @Test
    fun notCurrentWithImmediatelySettledTextIsDroppedSynchronously() = runTest(StandardTestDispatcher()) {
        val g = gate { "overlap" }
        assertTrue(g.askWith { false })
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Dropped), decisions)
        assertEquals(0, pendingCalls)
        assertTrue(g.isIdle)
        assertFalse(g.release())
    }

    @Test
    fun currentSelectionKeepsAddAndConfirmAndChecksCurrencyOnceAfterSettling() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        var checks = 0
        val g = gate { result.await() }
        g.askWith { checks++; true }
        assertEquals(0, checks)
        result.complete("overlap")
        runCurrent()
        assertEquals(1, checks)
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Confirm("overlap")), decisions)
        g.release()

        val noIssue = gate { null }
        noIssue.askWith { true }
        assertEquals(AddPlanConfirmDecision.Add, decisions.last())
    }

    @Test
    fun resetWhileResolvingNeverDeliversEvenAfterCompletionAndNextRequestWorks() = runTest(StandardTestDispatcher()) {
        val result = CompletableDeferred<String?>()
        var calls = 0
        var currentChecks = 0
        val g = gate { if (calls++ == 0) result.await() else null }
        g.askWith { currentChecks++; true }
        g.reset()
        result.complete("late")
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertTrue(decisions.isEmpty())
        assertEquals(0, currentChecks)
        assertTrue(g.isIdle)
        assertTrue(g.ask())
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
    }

    @Test
    fun resetWhileAwaitingAnswerMakesLaterAddAnywayReleaseFail() = runTest(StandardTestDispatcher()) {
        val g = gate { "overlap" }
        g.askWith { true }
        assertFalse(g.isIdle)
        g.reset()
        assertFalse(g.release())
        assertTrue(g.isIdle)
        assertEquals(1, decisions.size)
    }

    @Test
    fun endToEndConfirmStartsCheckBeforeDebounceAndMatchesCardText()= runTest(StandardTestDispatcher()) {
        val cardTexts = mutableListOf<String?>()
        var checkStartedAt = -1L
        val warning = AddPlanScheduleWarning(
            conflicts = listOf(PlannedTimeSlot("a", "T", Date(0), Date(1000)))
        )
        val evaluator = AddPlanConflictLiveEvaluator(
            scope = this,
            resolveNow = { null },
            check = {
                checkStartedAt = testScheduler.currentTime
                delay(50)
                warning
            },
            messageFor = { "overlap" },
            onText = { cardTexts += it }
        )
        evaluator.evaluate(ScheduleCandidate(Date(0), Date(1000)), null, emptyList())
        val g = gate { evaluator.settledText() }
        g.ask()
        runCurrent()
        assertEquals(0L, checkStartedAt)
        assertEquals(1, pendingCalls)
        advanceTimeBy(50)
        runCurrent()
        assertTrue(testScheduler.currentTime < AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS)
        assertEquals(listOf<String?>("overlap"), cardTexts)
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Confirm("overlap")), decisions)
    }

    @Test
    fun endToEndThrowingCheckAdds() = runTest(StandardTestDispatcher()) {
        val cardTexts = mutableListOf<String?>()
        val evaluator = AddPlanConflictLiveEvaluator(
            scope = this,
            resolveNow = { null },
            check = { delay(50); throw IllegalStateException("route") },
            messageFor = { "overlap" },
            onText = { cardTexts += it }
        )
        evaluator.evaluate(ScheduleCandidate(Date(0), Date(1000)), null, emptyList())
        val g = gate { evaluator.settledText() }
        g.ask()
        advanceTimeBy(60)
        runCurrent()
        assertEquals(listOf<AddPlanConfirmDecision>(AddPlanConfirmDecision.Add), decisions)
        assertTrue(cardTexts.isEmpty())
    }
}
