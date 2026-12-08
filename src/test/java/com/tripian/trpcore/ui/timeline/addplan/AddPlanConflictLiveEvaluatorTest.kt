package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.model.timeline.StepRouteInfo
import com.tripian.trpcore.domain.model.timeline.TravelShortfall
import com.tripian.trpcore.domain.usecase.timeline.CheckAddPlanScheduleUseCase
import com.tripian.trpcore.domain.usecase.timeline.GetTimelineStepRoutesUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalCoroutinesApi::class)
class AddPlanConflictLiveEvaluatorTest {

    private val minute = 60_000L
    private val base = 1_700_000_000_000L
    private fun at(min: Int) = Date(base + min * minute)
    private val candidate = ScheduleCandidate(at(100), at(160))
    private val here = coord(41.0, 29.0)
    private val far = coord(40.0, 28.0)

    private fun coord(lat: Double, lng: Double) = Coordinate().also { it.lat = lat; it.lng = lng }

    private fun slot(id: String, s: Int, e: Int) = PlannedTimeSlot(id, "T-$id", at(s), at(e), far)

    private val overlapWarning = AddPlanScheduleWarning(conflicts = listOf(slot("a", 120, 180)))
    private val travelWarning = AddPlanScheduleWarning(toNext = TravelShortfall(slot("n", 165, 200), 30, 5))
    private val message: (AddPlanScheduleWarning) -> String? = { w ->
        when {
            w.conflicts.isNotEmpty() -> "overlap"
            w.toNext != null -> "travel"
            else -> null
        }
    }

    private fun TestScope.evaluator(
        texts: MutableList<String?>,
        resolveNow: (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning? = { null },
        check: suspend (CheckAddPlanScheduleUseCase.Params) -> AddPlanScheduleWarning = { AddPlanScheduleWarning() }
    ) = AddPlanConflictLiveEvaluator(
        scope = this,
        resolveNow = resolveNow,
        check = check,
        messageFor = message,
        onText = { texts += it }
    )

    /** The use case runs on Dispatchers.IO, so the test yields real time until the published list reaches [size]. */
    private suspend fun TestScope.awaitTexts(texts: List<String?>, size: Int) {
        repeat(500) {
            runCurrent()
            if (texts.size >= size) return
            Thread.sleep(10)
        }
    }

    @Test
    fun overlapIsPublishedImmediatelyWithoutAdvancingTime() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts, resolveNow = { overlapWarning })
        e.evaluate(candidate, here, emptyList())
        assertEquals(listOf<String?>("overlap"), texts)
    }

    @Test
    fun routeResultIsPublishedOnlyAfterDebounce() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts, check = { travelWarning })
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertEquals(emptyList<String?>(), texts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf<String?>("travel"), texts)
    }

    @Test
    fun previousTextIsHiddenAtOnceWhenARouteCheckIsNeeded() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var immediate: AddPlanScheduleWarning? = overlapWarning
        val e = evaluator(texts, resolveNow = { immediate }, check = { travelWarning })
        e.evaluate(candidate, here, emptyList())
        immediate = null
        e.evaluate(candidate, here, emptyList())
        assertEquals(listOf("overlap", null), texts)
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(listOf("overlap", null, "travel"), texts)
    }

    @Test
    fun latestRequestWinsOverAnOlderSlowCheck() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var call = 0
        val e = evaluator(texts, check = {
            if (call++ == 0) {
                withContext(NonCancellable) { delay(5_000) }
                overlapWarning
            } else {
                travelWarning
            }
        })
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf<String?>("travel"), texts)
    }

    private fun TestScope.cancellableScope(job: Job) = CoroutineScope(StandardTestDispatcher(testScheduler) + job)

    @Test
    fun checkFinishingAfterScopeCancellationIsNotPublished() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val job = Job()
        val e = AddPlanConflictLiveEvaluator(
            scope = cancellableScope(job),
            resolveNow = { null },
            check = {
                withContext(NonCancellable) { delay(5_000) }
                travelWarning
            },
            messageFor = message,
            onText = { texts += it }
        )
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        runCurrent()
        job.cancel()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(emptyList<String?>(), texts)
    }

    @Test
    fun cancellingTheScopeCancelsASuspendedCheckWithoutPublishing() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val job = Job()
        var cancelled = false
        var completed = false
        val e = AddPlanConflictLiveEvaluator(
            scope = cancellableScope(job),
            resolveNow = { null },
            check = {
                try {
                    delay(5_000)
                } catch (c: CancellationException) {
                    cancelled = true
                    throw c
                }
                completed = true
                travelWarning
            },
            messageFor = message,
            onText = { texts += it }
        )
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        runCurrent()
        job.cancel()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(true, cancelled)
        assertEquals(false, completed)
        assertEquals(emptyList<String?>(), texts)
    }

    @Test
    fun rapidEvaluationsRunOnlyTheLastCheck() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var calls = 0
        val e = evaluator(texts, check = { calls++; travelWarning })
        repeat(5) { e.evaluate(candidate, here, emptyList()); advanceTimeBy(100) }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(listOf<String?>("travel"), texts)
    }

    @Test
    fun nullCandidateHidesVisibleText() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts, resolveNow = { overlapWarning })
        e.evaluate(candidate, here, emptyList())
        e.evaluate(null, here, emptyList())
        assertEquals(listOf("overlap", null), texts)
    }

    @Test
    fun nullCandidateCancelsPendingCheck() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var calls = 0
        val e = evaluator(texts, check = { calls++; travelWarning })
        e.evaluate(candidate, here, emptyList())
        e.evaluate(null, here, emptyList())
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, calls)
        assertEquals(emptyList<String?>(), texts)
    }

    @Test
    fun resetHidesTextAndCancelsPendingWork() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var immediate: AddPlanScheduleWarning? = overlapWarning
        var calls = 0
        val e = evaluator(texts, resolveNow = { immediate }, check = { calls++; travelWarning })
        e.evaluate(candidate, here, emptyList())
        immediate = null
        e.evaluate(candidate, here, emptyList())
        e.reset()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, calls)
        assertEquals(listOf("overlap", null), texts)
    }

    @Test
    fun resetHidesVisibleText() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts, resolveNow = { overlapWarning })
        e.evaluate(candidate, here, emptyList())
        e.reset()
        assertEquals(listOf("overlap", null), texts)
    }

    @Test
    fun sameTextIsNotSentTwiceInARow() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts, resolveNow = { overlapWarning })
        e.evaluate(candidate, here, emptyList())
        e.evaluate(candidate, here, emptyList())
        e.evaluate(candidate, here, emptyList())
        assertEquals(listOf<String?>("overlap"), texts)
    }

    @Test
    fun hiddenIsNotSentTwiceInARow() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        val e = evaluator(texts)
        e.evaluate(null, here, emptyList())
        e.reset()
        e.evaluate(null, here, emptyList())
        assertEquals(emptyList<String?>(), texts)
    }

    @Test
    fun failingCheckHidesText() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var immediate: AddPlanScheduleWarning? = overlapWarning
        val e = evaluator(texts, resolveNow = { immediate }, check = { throw IllegalStateException("boom") })
        e.evaluate(candidate, here, emptyList())
        immediate = null
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf("overlap", null), texts)
    }

    @Test
    fun failingResolveNowHidesText() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var fail = false
        val e = evaluator(texts, resolveNow = { if (fail) throw IllegalStateException("boom") else overlapWarning })
        e.evaluate(candidate, here, emptyList())
        fail = true
        e.evaluate(candidate, here, emptyList())
        assertEquals(listOf("overlap", null), texts)
    }

    @Test
    fun settledWarningWithoutIssueShowsNothingAndSkipsTheRouteCheck() = runTest(StandardTestDispatcher()) {
        val texts = mutableListOf<String?>()
        var calls = 0
        val e = evaluator(texts, resolveNow = { AddPlanScheduleWarning() }, check = { calls++; travelWarning })
        e.evaluate(candidate, here, emptyList())
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, calls)
        assertEquals(emptyList<String?>(), texts)
    }

    @Test
    fun secondEvaluateForSameLegsResolvesImmediatelyFromCache() = runTest(StandardTestDispatcher()) {
        val routes = mockk<GetTimelineStepRoutesUseCase>()
        coEvery { routes(any()) } returns listOf(StepRouteInfo(10_000.0, 30 * 60.0, false, null, 1))
        val useCase = CheckAddPlanScheduleUseCase(routes)
        val slots = listOf(slot("n", 165, 200))
        val texts = mutableListOf<String?>()
        val e = AddPlanConflictLiveEvaluator(
            scope = this,
            resolveNow = useCase::resolveWithoutRoutes,
            check = { useCase(it) },
            messageFor = message,
            onText = { texts += it }
        )
        e.evaluate(candidate, here, slots)
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        awaitTexts(texts, 1)
        assertEquals(listOf<String?>("travel"), texts)

        e.evaluate(ScheduleCandidate(at(101), at(161)), here, slots)
        assertEquals(listOf<String?>("travel"), texts)
        e.evaluate(null, here, slots)
        e.evaluate(candidate, here, slots)
        assertEquals(listOf("travel", null, "travel"), texts)
        coVerify(exactly = 1) { routes(any()) }
    }

    @Test
    fun resetClearsTheLegCache() = runTest(StandardTestDispatcher()) {
        val routes = mockk<GetTimelineStepRoutesUseCase>()
        coEvery { routes(any()) } returns listOf(StepRouteInfo(10_000.0, 30 * 60.0, false, null, 1))
        val useCase = CheckAddPlanScheduleUseCase(routes)
        val slots = listOf(slot("n", 165, 200))
        val texts = mutableListOf<String?>()
        val e = AddPlanConflictLiveEvaluator(
            scope = this,
            resolveNow = useCase::resolveWithoutRoutes,
            check = { useCase(it) },
            messageFor = message,
            onText = { texts += it }
        )
        e.evaluate(candidate, here, slots)
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        awaitTexts(texts, 1)
        e.reset()
        e.evaluate(candidate, here, slots)
        assertEquals(listOf("travel", null), texts)
        advanceTimeBy(AddPlanConflictLiveEvaluator.DEBOUNCE_MILLIS + 1)
        awaitTexts(texts, 3)
        assertEquals(listOf("travel", null, "travel"), texts)
        coVerify(exactly = 2) { routes(any()) }
    }
}
