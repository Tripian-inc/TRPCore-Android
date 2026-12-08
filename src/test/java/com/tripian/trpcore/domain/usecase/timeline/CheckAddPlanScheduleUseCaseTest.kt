package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.one.api.pois.model.Coordinate
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.RouteLegCache
import com.tripian.trpcore.domain.model.timeline.ScheduleCandidate
import com.tripian.trpcore.domain.model.timeline.StepRouteInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

class CheckAddPlanScheduleUseCaseTest {

    private val minute = 60_000L
    private val base = 1_700_000_000_000L
    private fun at(min: Int) = Date(base + min * minute)

    private val routes = mockk<GetTimelineStepRoutesUseCase>()
    private lateinit var useCase: CheckAddPlanScheduleUseCase

    private val here = coord(41.0, 29.0)
    private val candidate = ScheduleCandidate(at(100), at(160))

    @Before
    fun setUp() {
        useCase = CheckAddPlanScheduleUseCase(routes)
    }

    private fun slot(id: String, s: Int, e: Int, coord: Coordinate? = coord(40.0, 28.0)) =
        PlannedTimeSlot(id, "T-$id", at(s), at(e), coord)

    private fun route(toId: Int, seconds: Double) =
        StepRouteInfo(10_000.0, seconds, false, null, toId)

    private fun check(slots: List<PlannedTimeSlot>, coord: Coordinate? = here) =
        runBlocking { useCase(CheckAddPlanScheduleUseCase.Params(candidate, coord, slots)) }

    @Test
    fun conflictSkipsRouteLookup() {
        val w = check(listOf(slot("a", 120, 180)))
        assertEquals(1, w.conflicts.size)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun emptyDayNeedsNoRoute() {
        assertFalse(check(emptyList()).hasIssue)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun candidateWithoutCoordinateSkipsTravelCheck() {
        assertFalse(check(listOf(slot("p", 0, 90)), coord = null).hasIssue)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun zeroCandidateCoordinateSkipsTravelCheck() {
        assertFalse(check(listOf(slot("p", 0, 90)), coord = coord(0.0, 0.0)).hasIssue)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun neighbourWithoutCoordinateIsSkippedAndOthersStillChecked() {
        val captured = slot<GetTimelineStepRoutesUseCase.Params>()
        coEvery { routes(capture(captured)) } returns listOf(route(1, 60 * 30.0))
        val w = check(listOf(slot("p", 0, 90, coord = null), slot("n", 165, 200)))
        assertEquals(2, captured.captured.waypoints.size)
        assertNull(w.fromPrevious)
        assertNotNull(w.toNext)
        assertEquals(30, w.toNext!!.travelMinutes)
        assertEquals(5L, w.toNext!!.gapMinutes)
    }

    @Test
    fun bothNeighboursWithoutCoordinateSkipRouteLookup() {
        val w = check(listOf(slot("p", 0, 90, null), slot("n", 165, 200, null)))
        assertFalse(w.hasIssue)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun bothLegsUnreachableReportBothShortfalls() {
        coEvery { routes(any()) } returns listOf(route(0, 20 * 60.0), route(1, 30 * 60.0))
        val w = check(listOf(slot("p", 0, 90), slot("n", 170, 200)))
        assertEquals(20, w.fromPrevious?.travelMinutes)
        assertEquals(10L, w.fromPrevious?.gapMinutes)
        assertEquals(30, w.toNext?.travelMinutes)
        assertEquals(10L, w.toNext?.gapMinutes)
    }

    @Test
    fun reachableLegsProduceNoWarning() {
        coEvery { routes(any()) } returns listOf(route(0, 10 * 60.0), route(1, 10 * 60.0))
        assertFalse(check(listOf(slot("p", 0, 90), slot("n", 170, 200))).hasIssue)
    }

    @Test
    fun routeExceptionNeverBlocks() {
        coEvery { routes(any()) } throws RuntimeException("boom")
        assertFalse(check(listOf(slot("p", 0, 99))).hasIssue)
    }

    @Test
    fun routeTimeoutNeverBlocks() {
        coEvery { routes(any()) } coAnswers { delay(60_000); emptyList() }
        val started = System.currentTimeMillis()
        val w = check(listOf(slot("p", 0, 99)))
        val elapsed = System.currentTimeMillis() - started
        assertFalse(w.hasIssue)
        assertTrue("took $elapsed ms", elapsed < 10_000)
    }

    private val nearHere = coord(41.0 + 30.0 / 1.112e5, 29.0)
    private val farAway = coord(40.0, 28.0)
    private val dayMillis = 24L * 60 * minute

    private fun checkCandidate(c: ScheduleCandidate, slots: List<PlannedTimeSlot>) =
        runBlocking { useCase(CheckAddPlanScheduleUseCase.Params(c, here, slots)) }

    @Test
    fun fullDayCandidateOverlappingSlotsReportsNothingAndSkipsRoutes() {
        val c = ScheduleCandidate(at(100), Date(at(100).time + dayMillis))
        val w = checkCandidate(c, listOf(slot("a", 120, 180), slot("b", 300, 400)))
        assertFalse(w.hasIssue)
        assertTrue(w.conflicts.isEmpty())
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun candidateOneMinuteUnderFullDayStillReportsOverlap() {
        val c = ScheduleCandidate(at(100), Date(at(100).time + dayMillis - minute))
        val w = checkCandidate(c, listOf(slot("a", 120, 180)))
        assertEquals(1, w.conflicts.size)
    }

    @Test
    fun samePlacePreviousIsNotRoutedAndNeverReportedWhenNextIsAlsoNear() {
        val w = check(listOf(slot("p", 0, 99, nearHere), slot("n", 161, 200, nearHere)))
        assertFalse(w.hasIssue)
        assertNull(w.fromPrevious)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun samePlacePreviousWithTightGapIsSkippedWhileFarNextIsRoutedWithTwoWaypoints() {
        val captured = slot<GetTimelineStepRoutesUseCase.Params>()
        coEvery { routes(capture(captured)) } returns listOf(route(1, 60 * 30.0))
        val w = check(listOf(slot("p", 0, 99, nearHere), slot("n", 165, 200, farAway)))
        coVerify(exactly = 1) { routes(any()) }
        assertEquals(2, captured.captured.waypoints.size)
        assertEquals(farAway.lat, captured.captured.waypoints[1].coordinate.lat, 0.0)
        assertNull(w.fromPrevious)
        assertNotNull(w.toNext)
        assertEquals(30, w.toNext!!.travelMinutes)
        assertEquals(5L, w.toNext!!.gapMinutes)
    }

    @Test
    fun samePlaceNextIsSkippedWhileFarPreviousShortfallStillWorks() {
        val captured = slot<GetTimelineStepRoutesUseCase.Params>()
        coEvery { routes(capture(captured)) } returns listOf(route(0, 20 * 60.0))
        val w = check(listOf(slot("p", 0, 90, farAway), slot("n", 161, 200, nearHere)))
        coVerify(exactly = 1) { routes(any()) }
        assertEquals(2, captured.captured.waypoints.size)
        assertNull(w.toNext)
        assertEquals(20, w.fromPrevious?.travelMinutes)
        assertEquals(10L, w.fromPrevious?.gapMinutes)
    }

    private fun paramsWith(slots: List<PlannedTimeSlot>, cache: RouteLegCache?, c: ScheduleCandidate = candidate) =
        CheckAddPlanScheduleUseCase.Params(c, here, slots, cache)

    @Test
    fun resolveWithoutRoutesReturnsEmptyWarningForFullDayCandidate() {
        val c = ScheduleCandidate(at(100), Date(at(100).time + dayMillis))
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("a", 120, 180)), null, c))
        assertNotNull(w)
        assertFalse(w!!.hasIssue)
    }

    @Test
    fun resolveWithoutRoutesReturnsOverlapConflicts() {
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("a", 120, 180)), null))
        assertEquals(1, w?.conflicts?.size)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun resolveWithoutRoutesReturnsEmptyWarningWithoutCoordinate() {
        val p = CheckAddPlanScheduleUseCase.Params(candidate, null, listOf(slot("p", 0, 90)))
        assertFalse(useCase.resolveWithoutRoutes(p)!!.hasIssue)
    }

    @Test
    fun resolveWithoutRoutesReturnsEmptyWarningForZeroCoordinate() {
        val p = CheckAddPlanScheduleUseCase.Params(candidate, coord(0.0, 0.0), listOf(slot("p", 0, 90)))
        assertFalse(useCase.resolveWithoutRoutes(p)!!.hasIssue)
    }

    @Test
    fun resolveWithoutRoutesReturnsEmptyWarningWithoutRoutableNeighbour() {
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("p", 0, 90, null)), null))
        assertFalse(w!!.hasIssue)
    }

    @Test
    fun resolveWithoutRoutesReturnsNullWhenNoCacheIsGiven() {
        assertNull(useCase.resolveWithoutRoutes(paramsWith(listOf(slot("p", 0, 90)), null)))
    }

    @Test
    fun resolveWithoutRoutesReturnsNullWhenALegIsNotCached() {
        val cache = RouteLegCache().also { it.put(farAway, here, 20) }
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("p", 0, 90), slot("n", 170, 200)), cache))
        assertNull(w)
    }

    @Test
    fun resolveWithoutRoutesReturnsWarningWhenAllLegsAreCached() {
        val cache = RouteLegCache().also {
            it.put(farAway, here, 20)
            it.put(here, farAway, 30)
        }
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("p", 0, 90), slot("n", 170, 200)), cache))
        assertEquals(20, w?.fromPrevious?.travelMinutes)
        assertEquals(10L, w?.fromPrevious?.gapMinutes)
        assertEquals(30, w?.toNext?.travelMinutes)
        coVerify(exactly = 0) { routes(any()) }
    }

    @Test
    fun resolveWithoutRoutesReturnsCleanWarningWhenCachedLegsAreReachable() {
        val cache = RouteLegCache().also { it.put(farAway, here, 5) }
        val w = useCase.resolveWithoutRoutes(paramsWith(listOf(slot("p", 0, 90)), cache))
        assertFalse(w!!.hasIssue)
    }

    @Test
    fun executeStoresFetchedLegsInTheCache() {
        coEvery { routes(any()) } returns listOf(route(0, 20 * 60.0), route(1, 30 * 60.0))
        val cache = RouteLegCache()
        runBlocking { useCase(paramsWith(listOf(slot("p", 0, 90), slot("n", 170, 200)), cache)) }
        assertEquals(20, cache.minutes(farAway, here))
        assertEquals(30, cache.minutes(here, farAway))
    }

    @Test
    fun secondExecuteWithTheCacheMakesNoRouteCall() {
        coEvery { routes(any()) } returns listOf(route(0, 20 * 60.0), route(1, 30 * 60.0))
        val cache = RouteLegCache()
        val slots = listOf(slot("p", 0, 90), slot("n", 170, 200))
        runBlocking { useCase(paramsWith(slots, cache)) }
        val second = runBlocking { useCase(paramsWith(slots, cache)) }
        coVerify(exactly = 1) { routes(any()) }
        assertEquals(20, second.fromPrevious?.travelMinutes)
        assertEquals(30, second.toNext?.travelMinutes)
    }

    @Test
    fun executeRequestsOnlyTheMissingLegs() {
        val captured = slot<GetTimelineStepRoutesUseCase.Params>()
        coEvery { routes(capture(captured)) } returns listOf(route(1, 30 * 60.0))
        val cache = RouteLegCache().also { it.put(farAway, here, 20) }
        val w = runBlocking { useCase(paramsWith(listOf(slot("p", 0, 90), slot("n", 170, 200)), cache)) }
        assertEquals(listOf(0, 1), captured.captured.waypoints.map { it.stepId })
        assertEquals(20, w.fromPrevious?.travelMinutes)
        assertEquals(30, w.toNext?.travelMinutes)
        assertEquals(30, cache.minutes(here, farAway))
    }

    @Test
    fun failedFetchStoresNothingInTheCache() {
        coEvery { routes(any()) } throws RuntimeException("boom")
        val cache = RouteLegCache()
        val w = runBlocking { useCase(paramsWith(listOf(slot("p", 0, 99)), cache)) }
        assertFalse(w.hasIssue)
        assertNull(cache.minutes(farAway, here))
        coEvery { routes(any()) } returns listOf(route(0, 20 * 60.0))
        runBlocking { useCase(paramsWith(listOf(slot("p", 0, 99)), cache)) }
        coVerify(exactly = 2) { routes(any()) }
        assertEquals(20, cache.minutes(farAway, here))
    }

    @Test
    fun timedOutFetchStoresNothingAndTheNextExecuteRetries() {
        coEvery { routes(any()) } coAnswers { delay(60_000); emptyList() }
        val cache = RouteLegCache()
        val slots = listOf(slot("p", 0, 99))
        runBlocking { useCase(paramsWith(slots, cache)) }
        assertNull(cache.minutes(farAway, here))
        assertNull(useCase.resolveWithoutRoutes(paramsWith(slots, cache)))
        coEvery { routes(any()) } returns listOf(route(0, 20 * 60.0))
        runBlocking { useCase(paramsWith(slots, cache)) }
        coVerify(exactly = 2) { routes(any()) }
        assertEquals(20, cache.minutes(farAway, here))
    }

    private fun estimatedRoute(toId: Int, seconds: Double) =
        StepRouteInfo(10_000.0, seconds, false, null, toId, null, true)

    @Test
    fun estimatedRouteStillWarnsButIsNotCached() {
        coEvery { routes(any()) } returns listOf(estimatedRoute(0, 20 * 60.0))
        val cache = RouteLegCache()
        val slots = listOf(slot("p", 0, 90))
        val w = runBlocking { useCase(paramsWith(slots, cache)) }
        assertEquals(20, w.fromPrevious?.travelMinutes)
        assertEquals(10L, w.fromPrevious?.gapMinutes)
        assertNull(cache.minutes(farAway, here))
        assertNull(useCase.resolveWithoutRoutes(paramsWith(slots, cache)))
    }

    @Test
    fun secondExecuteAfterAnEstimatedRouteCallsTheRouteUseCaseAgain() {
        coEvery { routes(any()) } returns listOf(estimatedRoute(0, 20 * 60.0))
        val cache = RouteLegCache()
        val slots = listOf(slot("p", 0, 90))
        runBlocking { useCase(paramsWith(slots, cache)) }
        val second = runBlocking { useCase(paramsWith(slots, cache)) }
        coVerify(exactly = 2) { routes(any()) }
        assertEquals(20, second.fromPrevious?.travelMinutes)
    }

    @Test
    fun mixedRealAndEstimatedLegsCacheOnlyTheRealOneAndRetryRequestsTheMissingLeg() {
        val captured = mutableListOf<GetTimelineStepRoutesUseCase.Params>()
        coEvery { routes(capture(captured)) } returns listOf(route(0, 20 * 60.0), estimatedRoute(1, 30 * 60.0))
        val cache = RouteLegCache()
        val slots = listOf(slot("p", 0, 90), slot("n", 170, 200))
        val first = runBlocking { useCase(paramsWith(slots, cache)) }
        assertEquals(20, first.fromPrevious?.travelMinutes)
        assertEquals(30, first.toNext?.travelMinutes)
        assertEquals(20, cache.minutes(farAway, here))
        assertNull(cache.minutes(here, farAway))
        coEvery { routes(capture(captured)) } returns listOf(route(1, 30 * 60.0))
        runBlocking { useCase(paramsWith(slots, cache)) }
        assertEquals(2, captured.size)
        assertEquals(listOf(0, 1), captured[1].waypoints.map { it.stepId })
        assertEquals(30, cache.minutes(here, farAway))
    }

    private fun coord(lat: Double, lng: Double) = Coordinate().also { it.lat = lat; it.lng = lng }
}
