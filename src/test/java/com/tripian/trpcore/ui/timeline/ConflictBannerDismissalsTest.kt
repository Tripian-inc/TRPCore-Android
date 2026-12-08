package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import com.tripian.one.api.timeline.model.TimelineStep
import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictBannerDismissalsTest {

    private val dismissals = ConflictBannerDismissals()
    private val dayA = "2026-06-15"
    private val dayB = "2026-06-16"

    private fun step(id: Int, start: String = "2026-06-15 10:00:00", end: String = "2026-06-15 11:00:00") =
        TimelineStep().apply {
            this.id = id
            startDateTimes = start
            endDateTimes = end
        }

    private fun booked(
        bookingId: String? = null,
        activityId: String? = null,
        title: String? = null,
        start: String = "2026-06-15 09:00:00",
        end: String = "2026-06-15 10:00:00",
        conflict: Boolean = true
    ): TimelineDisplayItem.BookedActivity {
        val segment = TimelineSegment().apply {
            additionalData = TimelineSegmentAdditionalData().apply {
                this.bookingId = bookingId
                this.activityId = activityId
                this.title = title
                startDatetime = start
                endDatetime = end
            }
        }
        return TimelineDisplayItem.BookedActivity(segment = segment, isReserved = true, hasConflict = conflict)
    }

    @Test
    fun emptyIdsNeverShow() {
        assertFalse(dismissals.shouldShow(dayA, emptySet()))
    }

    @Test
    fun undismissedConflictShows() {
        assertTrue(dismissals.shouldShow(dayA, setOf("a")))
    }

    @Test
    fun dismissedIdsStayHidden() {
        dismissals.dismiss(dayA, setOf("a"))
        assertFalse(dismissals.shouldShow(dayA, setOf("a")))
        assertFalse(dismissals.shouldShow(dayA, setOf("a")))
    }

    @Test
    fun dismissingOneDayDoesNotHideAnother() {
        dismissals.dismiss(dayA, setOf("a"))
        assertTrue(dismissals.shouldShow(dayB, setOf("a")))
    }

    @Test
    fun differentIdsShowAgain() {
        dismissals.dismiss(dayA, setOf("a"))
        assertTrue(dismissals.shouldShow(dayA, setOf("a", "b")))
        assertTrue(dismissals.shouldShow(dayA, setOf("b")))
    }

    @Test
    fun subsetOfDismissedIdsStaysHiddenAndEqualSetToo() {
        dismissals.dismiss(dayA, setOf("A", "B"))
        assertFalse(dismissals.shouldShow(dayA, setOf("A")))
        assertFalse(dismissals.shouldShow(dayA, setOf("A", "B")))
    }

    @Test
    fun newIdShowsAndDismissalSurvivesUntilItStopsConflicting() {
        dismissals.dismiss(dayA, setOf("A", "B"))
        assertTrue(dismissals.shouldShow(dayA, setOf("A", "C")))
        assertFalse(dismissals.shouldShow(dayA, setOf("A")))
        assertFalse(dismissals.shouldShow(dayA, setOf("A", "B")))
    }

    @Test
    fun dismissalIsIsolatedPerDayForSubsets() {
        dismissals.dismiss(dayA, setOf("A", "B"))
        assertFalse(dismissals.shouldShow(dayA, setOf("A")))
        assertTrue(dismissals.shouldShow(dayB, setOf("A")))
    }

    @Test
    fun emptySetDropsRecordSoLaterSubsetShows() {
        dismissals.dismiss(dayA, setOf("A", "B"))
        assertFalse(dismissals.shouldShow(dayA, emptySet()))
        assertTrue(dismissals.shouldShow(dayA, setOf("A")))
    }

    @Test
    fun conflictsGoneCleansRecordSoReappearingIdsShow() {
        dismissals.dismiss(dayA, setOf("a"))
        assertFalse(dismissals.shouldShow(dayA, emptySet()))
        assertTrue(dismissals.shouldShow(dayA, setOf("a")))
    }

    @Test
    fun dismissingEmptyIdsRemovesRecord() {
        dismissals.dismiss(dayA, setOf("a"))
        dismissals.dismiss(dayA, emptySet())
        assertTrue(dismissals.shouldShow(dayA, setOf("a")))
    }


    @Test
    fun bookedIdPrefersBookingIdThenActivityIdThenTitle() {
        assertEquals(setOf("booked:B1"), ConflictBannerDismissals.conflictIdsOf(listOf(booked(bookingId = "B1", activityId = "A1", title = "T"))))
        assertEquals(setOf("booked:A1"), ConflictBannerDismissals.conflictIdsOf(listOf(booked(activityId = "A1", title = "T"))))
        assertEquals(setOf("booked:T"), ConflictBannerDismissals.conflictIdsOf(listOf(booked(title = "T"))))
    }

    @Test
    fun manualPoiAndPlanStepProduceStepIds() {
        val items = listOf(
            TimelineDisplayItem.ManualPoi(step = step(1), hasConflict = true),
            TimelineDisplayItem.PlanStep(step = step(2), hasConflict = true)
        )
        assertEquals(setOf("step:1", "step:2"), ConflictBannerDismissals.conflictIdsOf(items))
    }

    @Test
    fun nonConflictingItemsAreIgnored() {
        val items = listOf(
            booked(bookingId = "B1", conflict = false),
            TimelineDisplayItem.ManualPoi(step = step(1), hasConflict = false),
            TimelineDisplayItem.PlanStep(step = step(2), hasConflict = false)
        )
        assertTrue(ConflictBannerDismissals.conflictIdsOf(items).isEmpty())
    }

    @Test
    fun recommendationsContributeOneIdPerConflictingStepId() {
        val recommendations = TimelineDisplayItem.Recommendations(
            plan = TimelinePlan(),
            steps = listOf(step(5), step(6)),
            conflictingStepIds = setOf(5, 99)
        )
        assertEquals(setOf("step:5", "step:99"), ConflictBannerDismissals.conflictIdsOf(listOf(recommendations)))
    }

    @Test
    fun idsAreOrderIndependent() {
        val a = booked(bookingId = "B1")
        val b = TimelineDisplayItem.PlanStep(step = step(2), hasConflict = true)
        assertEquals(
            ConflictBannerDismissals.conflictIdsOf(listOf(a, b)),
            ConflictBannerDismissals.conflictIdsOf(listOf(b, a))
        )
    }

    @Test
    fun retimedItemKeepsItsIdAndStaysDismissed() {
        val before = ConflictBannerDismissals.conflictIdsOf(listOf(booked(bookingId = "B1")))
        val after = ConflictBannerDismissals.conflictIdsOf(listOf(booked(bookingId = "B1", start = "2026-06-15 09:30:00")))
        assertEquals(before, after)
        dismissals.dismiss(dayA, before)
        assertFalse(dismissals.shouldShow(dayA, after))
    }

    @Test
    fun addedConflictShowsAndResolvedConflictStaysHidden() {
        val one = ConflictBannerDismissals.conflictIdsOf(listOf(booked(bookingId = "B1")))
        val two = ConflictBannerDismissals.conflictIdsOf(listOf(booked(bookingId = "B1"), booked(bookingId = "B2")))
        dismissals.dismiss(dayA, one)
        assertTrue(dismissals.shouldShow(dayA, two))
        dismissals.dismiss(dayA, two)
        assertFalse(dismissals.shouldShow(dayA, one))
    }
}
