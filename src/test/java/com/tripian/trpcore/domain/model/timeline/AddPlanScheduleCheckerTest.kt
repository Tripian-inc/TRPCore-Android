package com.tripian.trpcore.domain.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.tripian.one.api.pois.model.Coordinate
import org.junit.Test
import java.util.Date

class AddPlanScheduleCheckerTest {

    private val minute = 60_000L
    private val base = 1_700_000_000_000L

    private fun at(min: Int) = Date(base + min * minute)

    private fun slot(id: String, startMin: Int, endMin: Int) =
        PlannedTimeSlot(id, "T-$id", at(startMin), at(endMin))

    private fun candidate(startMin: Int, endMin: Int) = ScheduleCandidate(at(startMin), at(endMin))

    @Test
    fun overlappingSlotIsAConflict() {
        val result = AddPlanScheduleChecker.conflicts(candidate(60, 120), listOf(slot("a", 90, 150)))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun slotEndingExactlyAtCandidateStartIsNotAConflict() {
        assertTrue(AddPlanScheduleChecker.conflicts(candidate(60, 120), listOf(slot("a", 0, 60))).isEmpty())
    }

    @Test
    fun slotStartingExactlyAtCandidateEndIsNotAConflict() {
        assertTrue(AddPlanScheduleChecker.conflicts(candidate(60, 120), listOf(slot("a", 120, 180))).isEmpty())
    }

    @Test
    fun slotContainingCandidateIsAConflict() {
        assertEquals(1, AddPlanScheduleChecker.conflicts(candidate(60, 90), listOf(slot("a", 0, 200))).size)
    }

    @Test
    fun candidateContainingSlotIsAConflict() {
        assertEquals(1, AddPlanScheduleChecker.conflicts(candidate(0, 200), listOf(slot("a", 60, 90))).size)
    }

    @Test
    fun multipleConflictsKeepOriginalOrder() {
        val result = AddPlanScheduleChecker.conflicts(
            candidate(60, 180),
            listOf(slot("b", 100, 130), slot("far", 300, 360), slot("a", 30, 70))
        )
        assertEquals(listOf("b", "a"), result.map { it.id })
    }

    @Test
    fun slotRunningPastMidnightConflictsWithEarlyCandidate() {
        val result = AddPlanScheduleChecker.conflicts(candidate(1450, 1500), listOf(slot("night", 1380, 1470)))
        assertEquals(1, result.size)
    }

    @Test
    fun neighboursPickLatestEndingPreviousFromUnsortedSlots() {
        val n = AddPlanScheduleChecker.neighbours(
            candidate(200, 260),
            listOf(slot("c", 400, 450), slot("p2", 100, 190), slot("p1", 10, 50), slot("n2", 500, 560))
        )
        assertEquals("p2", n.previous?.id)
        assertEquals("c", n.next?.id)
    }

    @Test
    fun touchingSlotsAreNeighbours() {
        val n = AddPlanScheduleChecker.neighbours(
            candidate(100, 160),
            listOf(slot("p", 40, 100), slot("n", 160, 200))
        )
        assertEquals("p", n.previous?.id)
        assertEquals("n", n.next?.id)
    }

    @Test
    fun neighboursAreNullWhenDayIsEmpty() {
        val n = AddPlanScheduleChecker.neighbours(candidate(100, 160), emptyList())
        assertNull(n.previous)
        assertNull(n.next)
    }

    @Test
    fun onlyPreviousExistsWhenCandidateIsLast() {
        val n = AddPlanScheduleChecker.neighbours(candidate(500, 560), listOf(slot("p", 0, 60)))
        assertEquals("p", n.previous?.id)
        assertNull(n.next)
    }

    @Test
    fun slotStartingBeforeDayStartAndEndingBeforeCandidateIsPrevious() {
        val n = AddPlanScheduleChecker.neighbours(candidate(100, 160), listOf(slot("early", -60, 30)))
        assertEquals("early", n.previous?.id)
    }

    @Test
    fun slotEndingAfterMidnightIsNextOnlyByItsStart() {
        val n = AddPlanScheduleChecker.neighbours(candidate(1000, 1060), listOf(slot("night", 1400, 1500)))
        assertEquals("night", n.next?.id)
        assertNull(n.previous)
    }

    @Test
    fun pointSlotsAreNeighbours() {
        val n = AddPlanScheduleChecker.neighbours(candidate(100, 160), listOf(slot("z1", 50, 50), slot("z2", 200, 200)))
        assertEquals("z1", n.previous?.id)
        assertEquals("z2", n.next?.id)
    }

    @Test
    fun slotEndingBeforeItsStartIsNeverANeighbour() {
        val n = AddPlanScheduleChecker.neighbours(candidate(100, 160), listOf(slot("bad1", 50, 40), slot("bad2", 220, 200)))
        assertNull(n.previous)
        assertNull(n.next)
    }

    @Test
    fun pointInsideCandidateIsAConflict() {
        assertEquals(listOf("p"), AddPlanScheduleChecker.conflicts(candidate(60, 120), listOf(slot("p", 90, 90))).map { it.id })
    }

    @Test
    fun pointAtCandidateEndIsNotAConflict() {
        assertTrue(AddPlanScheduleChecker.conflicts(candidate(60, 120), listOf(slot("p", 120, 120))).isEmpty())
    }

    @Test
    fun pointCandidateInsideSlotIsAConflict() {
        assertEquals(1, AddPlanScheduleChecker.conflicts(candidate(90, 90), listOf(slot("a", 60, 120))).size)
    }

    @Test
    fun pointCandidateAtSlotEndIsNotAConflict() {
        assertTrue(AddPlanScheduleChecker.conflicts(candidate(120, 120), listOf(slot("a", 60, 120))).isEmpty())
    }

    @Test
    fun twoPointsInTheSameMinuteConflict() {
        assertEquals(1, AddPlanScheduleChecker.conflicts(candidate(90, 90), listOf(slot("p", 90, 90))).size)
    }

    @Test
    fun twoPointsInDifferentMinutesDoNotConflict() {
        assertTrue(AddPlanScheduleChecker.conflicts(candidate(90, 90), listOf(slot("p", 91, 91))).isEmpty())
    }

    @Test
    fun gapMinutesIsWholeMinutesBetweenDates() {
        assertEquals(45L, AddPlanScheduleChecker.gapMinutes(at(0), at(45)))
    }

    @Test
    fun gapMinutesTruncatesPartialMinutes() {
        assertEquals(1L, AddPlanScheduleChecker.gapMinutes(at(0), Date(at(0).time + 119_000)))
    }

    @Test
    fun gapMinutesIsNeverNegative() {
        assertEquals(0L, AddPlanScheduleChecker.gapMinutes(at(60), at(0)))
    }

    @Test
    fun travelEqualToGapIsReachable() {
        assertFalse(AddPlanScheduleChecker.isUnreachable(30, 30))
    }

    @Test
    fun travelOneMinuteOverGapIsUnreachable() {
        assertTrue(AddPlanScheduleChecker.isUnreachable(31, 30))
    }

    @Test
    fun travelBelowGapIsReachable() {
        assertFalse(AddPlanScheduleChecker.isUnreachable(29, 30))
    }

    @Test
    fun zeroGapWithAnyTravelIsUnreachable() {
        assertTrue(AddPlanScheduleChecker.isUnreachable(1, 0))
    }

    @Test
    fun shortfallFromPreviousReportsTravelAndGap() {
        val prev = slot("p", 0, 60)
        val s = AddPlanScheduleChecker.shortfallFromPrevious(candidate(70, 130), prev, 25)
        assertEquals(prev, s?.slot)
        assertEquals(25, s?.travelMinutes)
        assertEquals(10L, s?.gapMinutes)
    }

    @Test
    fun noShortfallFromPreviousWhenTravelEqualsGap() {
        assertNull(AddPlanScheduleChecker.shortfallFromPrevious(candidate(70, 130), slot("p", 0, 60), 10))
    }

    @Test
    fun shortfallToNextReportsTravelAndGap() {
        val next = slot("n", 140, 200)
        val s = AddPlanScheduleChecker.shortfallToNext(candidate(70, 130), next, 11)
        assertEquals(next, s?.slot)
        assertEquals(11, s?.travelMinutes)
        assertEquals(10L, s?.gapMinutes)
    }

    @Test
    fun noShortfallToNextWhenTravelEqualsGap() {
        assertNull(AddPlanScheduleChecker.shortfallToNext(candidate(70, 130), slot("n", 140, 200), 10))
    }

    @Test
    fun warningHasIssueForConflictOrEitherShortfall() {
        val s = TravelShortfall(slot("x", 0, 10), 5, 1)
        assertTrue(AddPlanScheduleWarning(conflicts = listOf(slot("a", 0, 1))).hasIssue)
        assertTrue(AddPlanScheduleWarning(fromPrevious = s).hasIssue)
        assertTrue(AddPlanScheduleWarning(toNext = s).hasIssue)
        assertFalse(AddPlanScheduleWarning().hasIssue)
    }

    private val dayMillis = 24L * 60 * 60 * 1000

    private fun coord(lat: Double, lng: Double) = Coordinate().also { it.lat = lat; it.lng = lng }

    @Test
    fun candidateOfExactlyFullDaySpansFullDay() {
        assertTrue(AddPlanScheduleChecker.spansFullDay(ScheduleCandidate(Date(base), Date(base + dayMillis))))
    }

    @Test
    fun candidateLongerThanFullDaySpansFullDay() {
        assertTrue(AddPlanScheduleChecker.spansFullDay(ScheduleCandidate(Date(base), Date(base + dayMillis + minute))))
    }

    @Test
    fun candidateOneMinuteUnderFullDayDoesNotSpanFullDay() {
        assertFalse(AddPlanScheduleChecker.spansFullDay(ScheduleCandidate(Date(base), Date(base + dayMillis - minute))))
    }

    @Test
    fun distanceBetweenIdenticalPointsIsZeroNotNaN() {
        val d = AddPlanScheduleChecker.distanceMeters(coord(41.0, 29.0), coord(41.0, 29.0))
        assertFalse(d.isNaN())
        assertEquals(0.0, d, 0.0)
    }

    @Test
    fun oneDegreeOfLatitudeIsAboutOneHundredElevenKilometers() {
        val d = AddPlanScheduleChecker.distanceMeters(coord(0.0, 0.0), coord(1.0, 0.0))
        assertEquals(111_195.0, d, 500.0)
    }

    @Test
    fun pointsThirtyMetersApartAreTheSamePlace() {
        val offset = 30.0 / 1.112e5
        assertTrue(AddPlanScheduleChecker.isSamePlace(coord(41.0, 29.0), coord(41.0 + offset, 29.0)))
    }

    @Test
    fun pointsSeventyMetersApartAreNotTheSamePlace() {
        val offset = 70.0 / 1.112e5
        assertFalse(AddPlanScheduleChecker.isSamePlace(coord(41.0, 29.0), coord(41.0 + offset, 29.0)))
    }
}
