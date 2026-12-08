package com.tripian.trpcore.ui.timeline.adapter

import com.tripian.trpcore.util.LanguageConst
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeSlotLabelTest {

    private val format = SimpleDateFormat("HH:mm", Locale.US)
    private val translated: (String) -> String = { "Esnek" }
    private val echo: (String) -> String = { it }
    private val blank: (String) -> String = { "  " }

    private fun date(text: String) = format.parse(text)

    private fun mapItem(time: String?, isFlexible: Boolean = false, isTimePending: Boolean = false) =
        MapBottomItem(
            id = "a", order = 1, title = "t", imageUrl = null, time = time, type = "booked",
            isFlexible = isFlexible, isTimePending = isTimePending
        )

    @Test
    fun translatedValueIsUsed() {
        assertEquals("Esnek", TimeSlotLabel.flexible(translated))
    }

    @Test
    fun blankTranslationFallsBackToFlexible() {
        assertEquals("Flexible", TimeSlotLabel.flexible(blank))
    }

    @Test
    fun keyEchoFallsBackToFlexible() {
        assertEquals("Flexible", TimeSlotLabel.flexible(echo))
    }

    @Test
    fun translationIsRequestedByTheFlexibleShortKey() {
        var requested: String? = null
        TimeSlotLabel.flexible { requested = it; "x" }
        assertEquals(LanguageConst.TIMELINE_FLEXIBLE_SHORT, requested)
    }

    @Test
    fun pendingBookedActivityShowsFlexibleLabelEvenWithMidnightStart() {
        assertEquals("Esnek", TimeSlotLabel.bookedActivity(true, date("00:00"), date("23:59"), format, translated))
    }

    @Test
    fun knownStartAndEndShowRange() {
        assertEquals("09:00 - 10:30", TimeSlotLabel.bookedActivity(false, date("09:00"), date("10:30"), format, translated))
    }

    @Test
    fun startOnlyShowsStartOnly() {
        assertEquals("09:00", TimeSlotLabel.bookedActivity(false, date("09:00"), null, format, translated))
    }

    @Test
    fun sameMinuteEndShowsStartOnly() {
        assertEquals("09:00", TimeSlotLabel.bookedActivity(false, date("09:00"), date("09:00"), format, translated))
    }

    @Test
    fun missingStartWhenNotPendingShowsNothing() {
        assertNull(TimeSlotLabel.bookedActivity(false, null, null, format, translated))
    }

    @Test
    fun mapCardFlexibleItemShowsFlexibleLabel() {
        assertEquals("Esnek", TimeSlotLabel.mapCard(mapItem(null, isFlexible = true), translated))
    }

    @Test
    fun mapCardPendingItemShowsFlexibleLabel() {
        assertEquals("Esnek", TimeSlotLabel.mapCard(mapItem("00:00", isTimePending = true), translated))
    }

    @Test
    fun mapCardPlainTimeIsShown() {
        assertEquals("09:00", TimeSlotLabel.mapCard(mapItem("09:00"), translated))
    }

    @Test
    fun mapCardEmptyTimeShowsNothing() {
        assertNull(TimeSlotLabel.mapCard(mapItem(""), translated))
        assertNull(TimeSlotLabel.mapCard(mapItem(null), translated))
    }
}
