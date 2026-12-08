package com.tripian.trpcore.ui.timeline.poilisting

import com.tripian.trpcore.util.LanguageConst
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceCountLabelTest {

    @Test
    fun singularKeyOnlyForOne() {
        assertEquals(LanguageConst.ADD_PLAN_PLACE, PlaceCountLabel.labelKey(1))
        assertEquals("addPlan.label.place", PlaceCountLabel.labelKey(1))
    }

    @Test
    fun pluralKeyForZeroAndMany() {
        assertEquals(LanguageConst.ADD_PLAN_PLACES, PlaceCountLabel.labelKey(0))
        assertEquals(LanguageConst.ADD_PLAN_PLACES, PlaceCountLabel.labelKey(2))
        assertEquals("addPlan.label.places", PlaceCountLabel.labelKey(281))
    }

    @Test
    fun fallbackFollowsCount() {
        assertEquals("place", PlaceCountLabel.fallback(1))
        assertEquals("places", PlaceCountLabel.fallback(0))
        assertEquals("places", PlaceCountLabel.fallback(281))
    }

    @Test
    fun formatJoinsCountAndUnit() {
        assertEquals("1 place", PlaceCountLabel.format(1, "place"))
        assertEquals("281 places", PlaceCountLabel.format(281, "places"))
    }
}
