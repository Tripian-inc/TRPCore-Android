package com.tripian.trpcore.ui.timeline

import com.tripian.trpcore.domain.model.timeline.TimelineDisplayItem
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictBandRevealTest {

    private val idsA = setOf("a")
    private val idsB = setOf("a", "b")

    @Test
    fun firstPublishWithBandRevealsOnce() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        assertTrue(reveal.consume())
        assertFalse(reveal.consume())
    }

    @Test
    fun firstPublishWithoutBandDoesNotReveal() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", null)
        assertFalse(reveal.consume())
    }

    @Test
    fun sameDaySameIdsDoesNotRevealAgain() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.onPublished("d1", idsA)
        assertFalse(reveal.consume())
    }

    @Test
    fun changedIdsReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.onPublished("d1", idsB)
        assertTrue(reveal.consume())
    }

    @Test
    fun changedDayWithBandReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.onPublished("d2", idsA)
        assertTrue(reveal.consume())
    }

    @Test
    fun movingFromDayWithoutBandToDayWithBandReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", null)
        reveal.consume()
        reveal.onPublished("d2", idsA)
        assertTrue(reveal.consume())
    }

    @Test
    fun bandDisappearingDoesNotReveal() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.onPublished("d1", null)
        assertFalse(reveal.consume())
    }

    @Test
    fun pendingRevealIsClearedWhenBandGoesAway() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.onPublished("d1", null)
        assertFalse(reveal.consume())
    }

    @Test
    fun pendingRevealSurvivesRepublishOfSameBand() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.onPublished("d1", idsA)
        assertTrue(reveal.consume())
    }

    @Test
    fun forcedRevealWorksForUnchangedBand() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.withForcedReveal { reveal.onPublished("d1", idsA) }
        assertTrue(reveal.consume())
    }

    @Test
    fun forcedRevealWithoutBandDoesNotReveal() {
        val reveal = ConflictBandReveal()
        reveal.withForcedReveal { reveal.onPublished("d1", null) }
        assertFalse(reveal.consume())
    }

    @Test
    fun forcedFlagResetsAfterBlock() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        reveal.withForcedReveal { reveal.onPublished("d1", idsA) }
        reveal.consume()
        reveal.onPublished("d1", idsA)
        assertFalse(reveal.consume())
    }

    @Test
    fun forcedFlagResetsWhenBlockThrows() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsA)
        reveal.consume()
        try {
            reveal.withForcedReveal { throw IllegalStateException("boom") }
        } catch (_: IllegalStateException) {
        }
        reveal.onPublished("d1", idsA)
        assertFalse(reveal.consume())
    }

    @Test
    fun shouldRevealTruthTable() {
        val f = ConflictBandReveal.Companion::shouldReveal
        assertFalse(f(null, null, "d", null))
        assertFalse(f("d", idsA, "d", null))
        assertFalse(f("x", idsA, "d", null))
        assertTrue(f(null, null, "d", idsA))
        assertTrue(f("x", idsA, "d", idsA))
        assertTrue(f("d", null, "d", idsA))
        assertFalse(f("d", idsB, "d", idsA))
        assertTrue(f("d", idsA, "d", idsB))
        assertFalse(f("d", idsA, "d", idsA))
    }

    @Test
    fun shrinkingIdsOnSameDayDoesNotReveal() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsB)
        reveal.consume()
        reveal.onPublished("d1", idsA)
        assertFalse(reveal.consume())
    }

    @Test
    fun addedEntryWithOthersRemovedReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", setOf("a", "b"))
        reveal.consume()
        reveal.onPublished("d1", setOf("b", "c"))
        assertTrue(reveal.consume())
    }

    @Test
    fun emptyIdsAfterNonEmptyOnSameDayDoesNotReveal() {
        assertFalse(ConflictBandReveal.shouldReveal("d", idsA, "d", emptySet()))
    }

    @Test
    fun nullToIdsOnSameDayReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", null)
        reveal.consume()
        reveal.onPublished("d1", idsA)
        assertTrue(reveal.consume())
    }

    @Test
    fun forcedRevealWorksForShrunkBand() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsB)
        reveal.consume()
        reveal.withForcedReveal { reveal.onPublished("d1", idsA) }
        assertTrue(reveal.consume())
    }

    @Test
    fun pendingRevealSurvivesShrinkWhileBandShown() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", idsB)
        reveal.onPublished("d1", idsA)
        assertTrue(reveal.consume())
        assertFalse(reveal.consume())
    }

    private fun booked(bookingId: String, start: String = "2026-06-15 09:00:00"): TimelineDisplayItem.BookedActivity {
        val segment = TimelineSegment().apply {
            additionalData = TimelineSegmentAdditionalData().apply {
                this.bookingId = bookingId
                startDatetime = start
                endDatetime = "2026-06-15 10:00:00"
            }
        }
        return TimelineDisplayItem.BookedActivity(segment = segment, isReserved = true, hasConflict = true)
    }

    private fun ids(vararg items: TimelineDisplayItem) = ConflictBannerDismissals.conflictIdsOf(items.toList())

    @Test
    fun retimedItemsPublishedAgainOnSameDayDoNotReveal() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", ids(booked("A"), booked("B")))
        reveal.consume()
        reveal.onPublished("d1", ids(booked("A", start = "2026-06-15 09:30:00"), booked("B")))
        assertFalse(reveal.consume())
    }

    @Test
    fun newConflictIdOnSameDayReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", ids(booked("A")))
        reveal.consume()
        reveal.onPublished("d1", ids(booked("A"), booked("C")))
        assertTrue(reveal.consume())
    }

    @Test
    fun dayChangeWithSameIdsReveals() {
        val reveal = ConflictBandReveal()
        reveal.onPublished("d1", ids(booked("A")))
        reveal.consume()
        reveal.onPublished("d2", ids(booked("A")))
        assertTrue(reveal.consume())
    }

    @Test
    fun dismissedBandStaysHiddenWithoutRevealAndNewIdBringsItBack() {
        val dismissals = ConflictBannerDismissals()
        val reveal = ConflictBandReveal()
        fun publish(vararg items: TimelineDisplayItem): Set<String>? {
            val conflictIds = ids(*items)
            val band = conflictIds.takeIf { dismissals.shouldShow("d1", it) }
            reveal.onPublished("d1", band)
            return band
        }
        val initial = publish(booked("A"), booked("B"))
        assertTrue(initial != null)
        assertTrue(reveal.consume())
        dismissals.dismiss("d1", initial!!)
        assertEquals(null, publish(booked("A")))
        assertFalse(reveal.consume())
        assertTrue(publish(booked("A"), booked("C")) != null)
        assertTrue(reveal.consume())
    }
}
