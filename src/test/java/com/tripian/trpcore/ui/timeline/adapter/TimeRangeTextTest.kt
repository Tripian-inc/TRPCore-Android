package com.tripian.trpcore.ui.timeline.adapter

import com.tripian.trpcore.util.TimeSpanRule
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeRangeTextTest {

    @Test
    fun nullEndShowsOnlyStart() {
        assertEquals("09:00", TimeSpanRule.label("09:00", null))
    }

    @Test
    fun emptyEndShowsOnlyStart() {
        assertEquals("09:00", TimeSpanRule.label("09:00", ""))
    }

    @Test
    fun equalEndShowsOnlyStart() {
        assertEquals("09:00", TimeSpanRule.label("09:00", "09:00"))
    }

    @Test
    fun differentEndShowsRange() {
        assertEquals("09:00 - 10:30", TimeSpanRule.label("09:00", "10:30"))
    }
}
