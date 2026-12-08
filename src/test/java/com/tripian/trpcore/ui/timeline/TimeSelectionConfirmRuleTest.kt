package com.tripian.trpcore.ui.timeline

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeSelectionConfirmRuleTest {

    private fun can(start: String?, end: String?, allowMissing: Boolean = false, outside: Boolean = false) =
        TimeSelectionConfirmRule.canConfirm(start, end, allowMissing, outside)

    @Test
    fun missingStartCannotConfirm() = assertFalse(can(null, "11:00", allowMissing = true))

    @Test
    fun outsideOpeningHoursCannotConfirm() = assertFalse(can("10:00", "11:00", outside = true))

    @Test
    fun missingEndConfirmsWhenAllowed() = assertTrue(can("10:00", null, allowMissing = true))

    @Test
    fun missingEndCannotConfirmWhenNotAllowed() = assertFalse(can("10:00", null, allowMissing = false))

    @Test
    fun endAfterStartConfirms() = assertTrue(can("10:00", "11:00"))

    @Test
    fun endEqualToStartCannotConfirm() = assertFalse(can("10:00", "10:00"))

    @Test
    fun endBeforeStartCannotConfirm() = assertFalse(can("10:00", "09:00"))

    @Test
    fun missingEndAllowedButOutsideOpeningHoursCannotConfirm() =
        assertFalse(can("10:00", null, allowMissing = true, outside = true))
}
