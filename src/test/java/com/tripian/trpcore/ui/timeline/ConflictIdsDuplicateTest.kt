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

/** Conflict ids of items sharing a base id, such as both legs of a round-trip transfer. */
class ConflictIdsDuplicateTest {

    private fun booked(
        bookingId: String,
        conflict: Boolean,
        start: String = "2026-06-15 09:00:00",
        end: String = "2026-06-15 10:00:00"
    ): TimelineDisplayItem.BookedActivity {
        val segment = TimelineSegment().apply {
            additionalData = TimelineSegmentAdditionalData().apply {
                this.bookingId = bookingId
                startDatetime = start
                endDatetime = end
            }
        }
        return TimelineDisplayItem.BookedActivity(segment = segment, isReserved = true, hasConflict = conflict)
    }

    private fun ids(vararg items: TimelineDisplayItem) = ConflictBannerDismissals.conflictIdsOf(items.toList())

    @Test
    fun bothDuplicatesConflictingGetOrdinalSuffixesAndUniqueStaysPlain() {
        val result = ids(booked("X", true), booked("X", true), booked("Y", true))
        assertEquals(setOf("booked:X#0", "booked:X#1", "booked:Y"), result)
    }

    @Test
    fun onlySecondDuplicateConflictingKeepsWholeListOrdinal() {
        val result = ids(booked("X", false), booked("X", true), booked("Y", true))
        assertEquals(setOf("booked:X#1", "booked:Y"), result)
    }

    @Test
    fun onlyFirstDuplicateConflictingIsStillSuffixed() {
        assertEquals(setOf("booked:X#0"), ids(booked("X", true), booked("X", false)))
    }

    @Test
    fun secondLegConflictingTooRevealsBand() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", ids(booked("X", true), booked("X", false)))
        assertTrue(reveal.consume())
        reveal.onPublished("d1", ids(booked("X", true), booked("X", true)))
        assertTrue(reveal.consume())
    }

    @Test
    fun dismissalCoversFirstLegButNotSecondLeg() {
        val dismissals = ConflictBannerDismissals()
        val day = "d1"
        val first = ids(booked("X", true), booked("X", false))
        assertTrue(dismissals.shouldShow(day, first))
        dismissals.dismiss(day, first)
        assertFalse(dismissals.shouldShow(day, ids(booked("X", true), booked("X", false))))
        assertTrue(dismissals.shouldShow(day, ids(booked("X", true), booked("X", true))))
    }

    @Test
    fun retimingConflictingSecondTwinKeepsItsOrdinal() {
        val before = ids(booked("X", false), booked("X", true))
        val after = ids(
            booked("X", false),
            booked("X", true, start = "2026-06-15 16:00:00", end = "2026-06-15 17:00:00")
        )
        assertEquals(setOf("booked:X#1"), before)
        assertEquals(before, after)
    }

    @Test
    fun retimingConflictingFirstTwinKeepsItsOrdinal() {
        val before = ids(booked("X", true), booked("X", false))
        val after = ids(
            booked("X", true, start = "2026-06-15 09:30:00", end = "2026-06-15 10:30:00"),
            booked("X", false)
        )
        assertEquals(setOf("booked:X#0"), before)
        assertEquals(before, after)
    }

    private fun step(id: Int) = TimelineStep().apply { this.id = id }

    @Test
    fun duplicateStepIdsAcrossRecommendationsAndPlanStepAreOrdinalSuffixed() {
        val recommendations = TimelineDisplayItem.Recommendations(
            plan = TimelinePlan(),
            steps = listOf(step(7), step(9)),
            conflictingStepIds = setOf(7, 9)
        )
        val planStep = TimelineDisplayItem.PlanStep(step = step(7), hasConflict = true)
        assertEquals(setOf("step:7#0", "step:7#1", "step:9"), ids(recommendations, planStep))
    }

    @Test
    fun onlySecondOccurrenceOfDuplicateStepConflictingKeepsItsOrdinal() {
        val recommendations = TimelineDisplayItem.Recommendations(
            plan = TimelinePlan(),
            steps = listOf(step(7), step(9)),
            conflictingStepIds = setOf(9)
        )
        val planStep = TimelineDisplayItem.PlanStep(step = step(7), hasConflict = true)
        val result = ids(recommendations, planStep)
        assertTrue("step:7#1" in result)
        assertFalse("step:7#0" in result)
    }
}
