package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalCoroutinesApi::class)
class AddPlanConflictLiveEvaluatorSettledTextTest {

    private fun candidate(start: Long) = ScheduleCandidate(Date(start), Date(start + 1000))
    private fun warningFor(title: String) =
        AddPlanScheduleWarning(conflicts = listOf(PlannedTimeSlot("id-$title", title, Date(0), Date(1))))

    private val texts = mutableListOf<String?>()
    private var checkCalls = 0

    private fun TestScope.evaluator(
        resolveNow: (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning? = { null },
        check: suspend (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning
    ) = AddPlanConflictLiveEvaluator(
        scope = this,
        resolveNow = resolveNow,
        check = { checkCalls++; check(it) },
        messageFor = { w -> w.conflicts.firstOrNull()?.title },
        onText = { texts += it }
    )

    @Test
    fun noPendingCheckReturnsLastTextWithoutCheck() = runTest(StandardTestDispatcher()) {
        val e = evaluator(resolveNow = { warningFor("Louvre") }) { error("unused") }
        e.evaluate(candidate(0), null, emptyList())
        assertEquals("Louvre", e.settledText())
        assertEquals(0, checkCalls)
        assertEquals(listOf<String?>("Louvre"), texts)
    }

    @Test
    fun pendingCheckSkipsDebounce() = runTest(StandardTestDispatcher()) {
        val e = evaluator { delay(30); warningFor("Louvre") }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        advanceTimeBy(30)
        runCurrent()
        assertTrue(testScheduler.currentTime < AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS)
        assertEquals("Louvre", result.await())
        assertEquals(listOf<String?>("Louvre"), texts)
        assertEquals(1, checkCalls)
    }

    @Test
    fun debounceDoesNotRunCheckTwiceAfterSettledText() = runTest(StandardTestDispatcher()) {
        val e = evaluator { warningFor("Louvre") }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        runCurrent()
        result.await()
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS * 2)
        runCurrent()
        assertEquals(1, checkCalls)
        assertEquals(listOf<String?>("Louvre"), texts)
    }

    @Test
    fun supersededSelectionFollowsNewResult() = runTest(StandardTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val e = evaluator { params ->
            if (params.candidate.start.time == 0L) {
                gate.await()
                warningFor("old")
            } else {
                warningFor("new")
            }
        }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        runCurrent()
        e.evaluate(candidate(5000), null, emptyList())
        runCurrent()
        assertEquals("new", result.await())
        assertEquals(listOf<String?>("new"), texts)
    }

    @Test
    fun resetWhileWaitingReturnsNull() = runTest(StandardTestDispatcher()) {
        val e = evaluator { delay(100); warningFor("Louvre") }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        runCurrent()
        e.reset()
        runCurrent()
        assertNull(result.await())
        assertTrue(texts.isEmpty())
    }

    @Test
    fun resetBeforeAskReturnsNull() = runTest(StandardTestDispatcher()) {
        val e = evaluator { warningFor("Louvre") }
        e.evaluate(candidate(0), null, emptyList())
        e.reset()
        assertNull(e.settledText())
    }

    @Test
    fun failingCheckReturnsNullAndKeepsCardHidden() = runTest(StandardTestDispatcher()) {
        val e = evaluator { throw IllegalStateException("route") }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        runCurrent()
        assertNull(result.await())
        assertTrue(texts.isEmpty())
    }

    @Test
    fun timeoutCancellationInCheckReturnsNull() = runTest(StandardTestDispatcher()) {
        val e = evaluator { throw CancellationException("timeout") }
        e.evaluate(candidate(0), null, emptyList())
        val result = async { e.settledText() }
        runCurrent()
        assertNull(result.await())
        assertTrue(texts.isEmpty())
    }

    @Test
    fun existingBehaviourKeepsCardHiddenUntilDebounce() = runTest(StandardTestDispatcher()) {
        val e = evaluator { warningFor("Louvre") }
        e.evaluate(candidate(0), null, emptyList())
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertFalse(texts.isNotEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf<String?>("Louvre"), texts)
    }
}
