package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.util.LanguageConst
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UnavailableDaysInfoTest {

    private var previousCore: TRPCore? = null
    private var translation: String = ""

    @Before
    fun setUp() {
        previousCore = runCatching { TRPCore.core }.getOrNull()
        val misc = mockk<MiscRepository>()
        every { misc.getLanguageValueForKey(any()) } answers { translation }
        val core = mockk<TRPCore>(relaxed = true)
        every { core.miscRepository } returns misc
        TRPCore.core = core
    }

    @After
    fun tearDown() {
        previousCore?.let { TRPCore.core = it }
    }

    private val days = listOf("2026-12-01", "2026-12-02", "2026-12-03")

    @Test
    fun nullAvailableDaysHidesInfo() {
        assertFalse(TimePickerHints.showsUnavailableDaysInfo(days, null, false))
    }

    @Test
    fun allDaysAvailableHidesInfo() {
        assertFalse(TimePickerHints.showsUnavailableDaysInfo(days, days.toSet(), false))
    }

    @Test
    fun oneMissingDayShowsInfo() {
        assertTrue(TimePickerHints.showsUnavailableDaysInfo(days, setOf("2026-12-01", "2026-12-03"), false))
    }

    @Test
    fun unavailableForTripHidesInfo() {
        assertFalse(TimePickerHints.showsUnavailableDaysInfo(days, emptySet(), true))
    }

    @Test
    fun emptyTripDaysHidesInfo() {
        assertFalse(TimePickerHints.showsUnavailableDaysInfo(emptyList(), setOf("2026-12-01"), false))
    }

    @Test
    fun emptyAvailableSetShowsInfo() {
        assertTrue(TimePickerHints.showsUnavailableDaysInfo(days, emptySet(), false))
    }

    @Test
    fun languageKeyValueIsStable() {
        assertEquals("addPlan.activity.unavailableDaysInfo", LanguageConst.ADD_PLAN_UNAVAILABLE_DAYS_INFO)
    }

    @Test
    fun blankTranslationFallsBack() {
        translation = ""
        assertEquals(TimePickerHints.UNAVAILABLE_DAYS_INFO_FALLBACK, TimePickerHints.unavailableDaysInfoText())
    }

    @Test
    fun keyEchoFallsBack() {
        translation = LanguageConst.ADD_PLAN_UNAVAILABLE_DAYS_INFO
        assertEquals(TimePickerHints.UNAVAILABLE_DAYS_INFO_FALLBACK, TimePickerHints.unavailableDaysInfoText())
    }

    @Test
    fun translationIsUsedWhenPresent() {
        translation = "Gris"
        assertEquals("Gris", TimePickerHints.unavailableDaysInfoText())
        assertNotEquals(TimePickerHints.UNAVAILABLE_DAYS_INFO_FALLBACK, TimePickerHints.unavailableDaysInfoText())
    }
}
