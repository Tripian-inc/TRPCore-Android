package com.tripian.trpcore.ui.timeline.addplan

import com.tripian.trpcore.base.TRPCore
import com.tripian.trpcore.repository.MiscRepository
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Date

class TimePickerHintsTest {

    private var previousCore: TRPCore? = null

    @Before
    fun setUp() {
        previousCore = runCatching { TRPCore.core }.getOrNull()
        val misc = mockk<MiscRepository>()
        every { misc.getLanguageValueForKey(any()) } answers { firstArg() }
        val core = mockk<TRPCore>(relaxed = true)
        every { core.miscRepository } returns misc
        TRPCore.core = core
    }

    @After
    fun tearDown() {
        previousCore?.let { TRPCore.core = it }
    }

    @Test
    fun hintWithSuffixIsOneLine() {
        assertEquals("Hint (GMT+3)", TimePickerHints.composeInfoText("Hint", " (GMT+3)", null))
    }

    @Test
    fun pastLineIsAppendedOnNewLine() {
        assertEquals("Hint (GMT)\nPast", TimePickerHints.composeInfoText("Hint", " (GMT)", "Past"))
    }

    @Test
    fun pastLineAloneIsKeptWithoutSuffix() {
        assertEquals("Past", TimePickerHints.composeInfoText("Hint", null, "Past"))
    }

    @Test
    fun blankPastLineIsIgnored() {
        assertEquals("Hint (GMT)", TimePickerHints.composeInfoText("Hint", " (GMT)", "  "))
    }

    @Test
    fun nothingToShowIsNull() {
        assertNull(TimePickerHints.composeInfoText("Hint", null, null))
        assertNull(TimePickerHints.composeInfoText("Hint", null, ""))
    }

    @Test
    fun infoTextShowsPastTimesLineOnlyWithTodayFloor() {
        val day = Date()
        val withFloor = TimePickerHints.infoText("Europe/Istanbul", day, true)!!
        val withoutFloor = TimePickerHints.infoText("Europe/Istanbul", day, false)!!
        assertEquals(listOf(TimePickerHints.LOCAL_TIME_HINT_FALLBACK + " (GMT+3)", TimePickerHints.PAST_TIMES_UNAVAILABLE_FALLBACK), withFloor.split("\n"))
        assertEquals(TimePickerHints.LOCAL_TIME_HINT_FALLBACK + " (GMT+3)", withoutFloor)
    }

    @Test
    fun infoTextWithoutOffsetShowsOnlyThePastTimesLine() {
        assertEquals(TimePickerHints.PAST_TIMES_UNAVAILABLE_FALLBACK, TimePickerHints.infoText(null, Date(), true))
    }

    @Test
    fun infoTextWithoutOffsetAndWithoutTodayFloorIsNull() {
        assertNull(TimePickerHints.infoText(null, Date(), false))
        assertNull(TimePickerHints.infoText("Europe/Istanbul", null, false))
    }
}
