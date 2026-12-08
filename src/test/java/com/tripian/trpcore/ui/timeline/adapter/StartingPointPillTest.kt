package com.tripian.trpcore.ui.timeline.adapter

import org.junit.Assert.assertEquals
import org.junit.Test

class StartingPointPillTest {

    @Test
    fun singleLineIsAFullPill() {
        assertEquals(20f, StartingPointPill.cornerRadiusPx(40, 2f), 0.001f)
    }

    @Test
    fun tallContainerCapsTheRadiusAtEighteenDp() {
        assertEquals(54f, StartingPointPill.cornerRadiusPx(400, 3f), 0.001f)
    }
}
