package com.tripian.trpcore.ui.timeline.poilisting

import com.tripian.trpcore.domain.model.timeline.AddPlanTimeRules
import com.tripian.trpcore.ui.timeline.TimeSelectionConfirmRule
import com.tripian.trpcore.util.CityTimeZones
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Pure rules of the add-mode time sheet: inline priority, per-day bounds, day lookup. */
class PoiAddDayRulesTest {

    private val originalZone: TimeZone = TimeZone.getDefault()
    private val zoneId = "Europe/Madrid"

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun day(year: Int, month: Int, dayOfMonth: Int): Date =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, dayOfMonth, 12, 0, 0)
        }.time

    private fun state(
        duplicate: Boolean = false,
        past: Boolean = false,
        conflict: String? = null
    ) = PoiAddDayRules.inlineState(duplicate, past, conflict, "dup", "past")

    @Test
    fun testDuplicateWinsOverPastAndConflict() {
        val result = state(duplicate = true, past = true, conflict = "overlap")
        assertEquals(PoiAddInlineKind.DUPLICATE, result.kind)
        assertEquals("dup", result.text)
        assertTrue(result.blocksConfirm)
    }

    @Test
    fun testPastStartWinsOverConflictAndBlocksConfirm() {
        val result = state(past = true, conflict = "overlap")
        assertEquals(PoiAddInlineKind.PAST_TIME, result.kind)
        assertEquals("past", result.text)
        assertTrue(result.blocksConfirm)
    }

    @Test
    fun testConflictShowsItsTextAndDoesNotBlockConfirm() {
        val result = state(conflict = "overlap")
        assertEquals(PoiAddInlineKind.CONFLICT, result.kind)
        assertEquals("overlap", result.text)
        assertFalse(result.blocksConfirm)
    }

    @Test
    fun testBlankOrMissingConflictIsNone() {
        assertEquals(PoiAddInlineState.NONE, state(conflict = null))
        assertEquals(PoiAddInlineState.NONE, state(conflict = "  "))
        assertEquals(PoiAddInlineState.NONE, state(conflict = ""))
    }

    @Test
    fun testBlockingInlineMessageDisablesConfirmEvenWithValidTimes() {
        assertTrue(TimeSelectionConfirmRule.canConfirm("10:00", "11:00", false, false))
        assertFalse(TimeSelectionConfirmRule.canConfirm("10:00", "11:00", false, false, isBlockedByInlineMessage = true))
    }

    @Test
    fun testNonBlockingInlineStateKeepsConfirmEnabled() {
        val blocks = state(conflict = "overlap").blocksConfirm
        assertTrue(TimeSelectionConfirmRule.canConfirm("10:00", "11:00", false, false, isBlockedByInlineMessage = blocks))
    }

    @Test
    fun testFutureDayHasNoFloorAndDefaultsToNine() {
        val times = PoiAddDayRules.dayTimes(day(2099, 1, 5), zoneId)
        assertNull(times.minTime)
        assertEquals("09:00", times.defaultStartTime)
    }

    @Test
    fun testCityTodayFloorsAtTheRoundedNowSlot() {
        val now = CityTimeZones.nowInZone(zoneId)
        val today = day(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
        val times = PoiAddDayRules.dayTimes(today, zoneId)
        assertEquals(CityTimeZones.minSelectableTimeRounded(today, zoneId), times.minTime)
        assertEquals(CityTimeZones.defaultStartTime(today, zoneId), times.defaultStartTime)
    }

    @Test
    fun testPastDayFloorIsTheEndOfDay() {
        assertEquals("23:59", PoiAddDayRules.dayTimes(day(2020, 1, 5), zoneId).minTime)
    }

    @Test
    fun testPreselectedIndexIsTheListingDay() {
        val days = listOf(day(2099, 1, 1), day(2099, 1, 2), day(2099, 1, 3))
        assertEquals(1, PoiAddDayRules.indexOfDay(days, day(2099, 1, 2)))
    }

    @Test
    fun testIndexOfDayMatchesByCalendarDayIgnoringTime() {
        val days = listOf(day(2099, 1, 1), day(2099, 1, 2))
        val lateEvening = Calendar.getInstance().apply { clear(); set(2099, 0, 2, 23, 30) }.time
        assertEquals(1, PoiAddDayRules.indexOfDay(days, lateEvening))
    }

    @Test
    fun testIndexIsMinusOneWhenDayIsAbsentOrNull() {
        val days = listOf(day(2099, 1, 1))
        assertEquals(-1, PoiAddDayRules.indexOfDay(days, day(2099, 2, 1)))
        assertEquals(-1, PoiAddDayRules.indexOfDay(days, null))
    }

    @Test
    fun testEmptyDayListGivesNoIndexSoNoDayRow() {
        assertEquals(-1, PoiAddDayRules.indexOfDay(emptyList(), day(2099, 1, 1)))
    }

    @Test
    fun testEarlyStartBlocksOnCityTodayAndClearsOnFutureDayAtFixedNow() {
        val now = Calendar.getInstance(TimeZone.getTimeZone(zoneId)).apply {
            clear()
            set(2030, Calendar.JUNE, 15, 10, 0, 0)
        }
        val today = day(2030, 6, 15)
        val future = day(2030, 6, 16)

        fun stateFor(selected: Date) = state(
            past = AddPlanTimeRules.isStartInPast(selected, "08:00", now)
        )

        val onFuture = stateFor(future)
        assertEquals(PoiAddInlineState.NONE, onFuture)
        assertTrue(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, onFuture.blocksConfirm))

        val onToday = stateFor(today)
        assertEquals(PoiAddInlineKind.PAST_TIME, onToday.kind)
        assertEquals("past", onToday.text)
        assertFalse(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, onToday.blocksConfirm))

        val backOnFuture = stateFor(future)
        assertEquals(PoiAddInlineState.NONE, backOnFuture)
        assertTrue(TimeSelectionConfirmRule.canConfirm("08:00", "09:00", false, false, backOnFuture.blocksConfirm))
    }

    @Test
    fun testIsDuplicateOnlyOnTheDayThatHoldsThePlace() {
        val planned = mapOf("2099-01-01" to listOf("p1"))
        assertTrue(PoiAddDayRules.isDuplicate("p1", day(2099, 1, 1), planned))
        assertFalse(PoiAddDayRules.isDuplicate("p1", day(2099, 1, 2), planned))
        assertFalse(PoiAddDayRules.isDuplicate("p2", day(2099, 1, 1), planned))
        assertFalse(PoiAddDayRules.isDuplicate(null, day(2099, 1, 1), planned))
        assertFalse(PoiAddDayRules.isDuplicate("p1", null, planned))
    }

    @Test
    fun testReturnDayIndexUsesTargetDayOrFallback() {
        val days = listOf(day(2099, 1, 1), day(2099, 1, 2), day(2099, 1, 3))
        assertEquals(2, PoiAddDayRules.returnDayIndex(days, day(2099, 1, 3), 0))
        assertEquals(7, PoiAddDayRules.returnDayIndex(days, day(2099, 3, 3), 7))
    }

    @Test
    fun testDayKeyFormat() {
        assertEquals("2099-01-05", PoiAddDayRules.dayKey(day(2099, 1, 5)))
    }
}
