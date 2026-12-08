package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.domain.model.timeline.AddPlanScheduleWarning
import com.tripian.trpcore.domain.model.timeline.PlannedTimeSlot
import com.tripian.trpcore.domain.model.timeline.TravelShortfall
import com.tripian.trpcore.util.LanguageConst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class AddPlanConflictMessageTest {

    private fun slot(title: String) = PlannedTimeSlot("id-$title", title, Date(0), Date(1000))

    private val keyEcho: (String) -> String = { it }
    private val blank: (String) -> String = { "" }

    private fun lookupOf(key: String, value: String): (String) -> String = { if (it == key) value else it }

    @Test
    fun singleConflictUsesNamePlaceholder() {
        val t = AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("Louvre"))), keyEcho)
        assertEquals("This time overlaps with Louvre.", t)
    }

    @Test
    fun multipleConflictsUseCountPlaceholder() {
        val t = AddPlanConflictMessage.text(
            AddPlanScheduleWarning(conflicts = listOf(slot("A"), slot("B"), slot("C"))), keyEcho
        )
        assertEquals("This time overlaps with 3 plans on this day.", t)
    }

    @Test
    fun noIssueReturnsNull() {
        assertNull(AddPlanConflictMessage.text(AddPlanScheduleWarning(), keyEcho))
    }

    @Test
    fun previousOnlyFillsAllPlaceholders() {
        val w = AddPlanScheduleWarning(fromPrevious = TravelShortfall(slot("Cafe"), 25, 10))
        assertEquals(
            "It takes about 25 min to get here from Cafe, but there are only 10 min between them.",
            AddPlanConflictMessage.text(w, keyEcho)
        )
    }

    @Test
    fun nextOnlyFillsAllPlaceholders() {
        val w = AddPlanScheduleWarning(toNext = TravelShortfall(slot("Hotel"), 40, 5))
        assertEquals(
            "It takes about 40 min to get to Hotel from here, but there are only 5 min between them.",
            AddPlanConflictMessage.text(w, keyEcho)
        )
    }

    @Test
    fun bothTravelSentencesAreJoinedBySingleSpaceInOrder() {
        val w = AddPlanScheduleWarning(
            fromPrevious = TravelShortfall(slot("P"), 20, 5),
            toNext = TravelShortfall(slot("N"), 30, 6)
        )
        assertEquals(
            "It takes about 20 min to get here from P, but there are only 5 min between them. " +
                "It takes about 30 min to get to N from here, but there are only 6 min between them.",
            AddPlanConflictMessage.text(w, keyEcho)
        )
    }

    @Test
    fun blankLookupFallsBackToDefaults() {
        val t = AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("A"))), blank)
        assertEquals("This time overlaps with A.", t)
    }

    @Test
    fun backendValueWinsOverFallback() {
        val lookup = lookupOf(LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_SINGLE, "Choca con %1\$@")
        assertEquals(
            "Choca con X",
            AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("X"))), lookup)
        )
    }

    @Test
    fun dollarSTranslationDoesNotCrashAndIsKeptVerbatim() {
        val lookup = lookupOf(LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_SINGLE, "Overlaps %1\$s")
        assertEquals(
            "Overlaps %1\$s",
            AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("X"))), lookup)
        )
    }

    @Test
    fun plainPercentSTranslationDoesNotCrash() {
        val lookup = lookupOf(LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_SINGLE, "Overlaps %s")
        assertEquals(
            "Overlaps %s",
            AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("X"))), lookup)
        )
    }

    @Test
    fun translationWithoutMarkersIsReturnedAsIs() {
        val lookup = lookupOf(LanguageConst.ADD_PLAN_CONFLICT_TRAVEL_TO_NEXT, "Too tight")
        val w = AddPlanScheduleWarning(toNext = TravelShortfall(slot("N"), 30, 6))
        assertEquals("Too tight", AddPlanConflictMessage.text(w, lookup))
    }

    @Test
    fun extraMarkersStayUnexpanded() {
        val lookup = lookupOf(LanguageConst.ADD_PLAN_CONFLICT_OVERLAP_SINGLE, "%1\$@ and %4\$@ and %1\$@")
        assertEquals(
            "X and %4\$@ and X",
            AddPlanConflictMessage.text(AddPlanScheduleWarning(conflicts = listOf(slot("X"))), lookup)
        )
    }

    @Test
    fun planNameContainingPercentIsInsertedLiterally() {
        val title = "100% Fun %2\$@ %3\$@ \$1 \\"
        val w = AddPlanScheduleWarning(fromPrevious = TravelShortfall(slot(title), 25, 10))
        assertEquals(
            "It takes about 25 min to get here from $title, but there are only 10 min between them.",
            AddPlanConflictMessage.text(w, keyEcho)
        )
    }

    @Test
    fun overlapNameContainingMarkerIsNotReexpanded() {
        val w = AddPlanScheduleWarning(conflicts = listOf(slot("%1\$@ %2")))
        assertEquals("This time overlaps with %1\$@ %2.", AddPlanConflictMessage.text(w, keyEcho))
        assertNotNull(AddPlanConflictMessage.text(w, keyEcho))
    }

    @Test
    fun dialogLabelsUseLookupValues() {
        val lookup: (String) -> String = {
            when (it) {
                LanguageConst.TIME_OVERLAP -> "T"
                LanguageConst.ADD_PLAN_CONFLICT_ADD_ANYWAY -> "A"
                LanguageConst.CHANGE_TIME -> "C"
                else -> it
            }
        }
        assertEquals(AddPlanConflictMessage.DialogLabels("T", "A", "C"), AddPlanConflictMessage.dialogLabels(lookup))
    }

    @Test
    fun dialogLabelsFallBackWhenLookupReturnsKey() {
        assertEquals(
            AddPlanConflictMessage.DialogLabels("Time overlap", "Add anyway", "Change Time"),
            AddPlanConflictMessage.dialogLabels(keyEcho)
        )
    }

    @Test
    fun dialogLabelsFallBackWhenLookupIsBlank() {
        assertEquals(
            AddPlanConflictMessage.DialogLabels("Time overlap", "Add anyway", "Change Time"),
            AddPlanConflictMessage.dialogLabels(blank)
        )
    }

    @Test
    fun dialogLabelKeysAreStable() {
        assertEquals("timeline.timeOverlap", LanguageConst.TIME_OVERLAP)
        assertEquals("addPlan.conflict.addAnyway", LanguageConst.ADD_PLAN_CONFLICT_ADD_ANYWAY)
        assertEquals("timeline.label.changeTime", LanguageConst.CHANGE_TIME)
    }
}
