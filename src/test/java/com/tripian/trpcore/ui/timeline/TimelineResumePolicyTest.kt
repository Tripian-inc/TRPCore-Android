package com.tripian.trpcore.ui.timeline

import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.trpcore.domain.model.itinerary.ItineraryWithActivities
import com.tripian.trpcore.ui.timeline.TimelineResumePolicy.DayRange
import com.tripian.trpcore.ui.timeline.TimelineResumePolicy.Decision
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pins the resume/recreate decision and the calendar-day parsing, mirroring the iOS policy tests. */
class TimelineResumePolicyTest {

    private val defaultZone = TimeZone.getDefault()

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultZone)
    }

    private fun segment(title: String, start: String?, end: String?, available: Boolean) =
        TimelineSegment().apply {
            this.title = title
            this.available = available
            startDate = start
            endDate = end
        }

    private fun sentinel(start: String?, end: String?) = segment("TimelineDate", start, end, false)

    private fun plain(start: String?, end: String?) = segment("Tour", start, end, true)

    private fun timeline(vararg segments: TimelineSegment) = Timeline().apply {
        tripProfile = TimelineProfile().apply { this.segments = segments.toList() }
    }

    private fun itinerary(start: String, end: String) = ItineraryWithActivities(
        startDatetime = start,
        endDatetime = end,
        uniqueId = "unique-fake"
    )

    private fun decide(timeline: Timeline, start: String, end: String) =
        TimelineResumePolicy.decide(
            TimelineResumePolicy.timelineDayRange(timeline),
            TimelineResumePolicy.itineraryDayRange(itinerary(start, end))
        )

    @Test
    fun `test overlapping ranges resume`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-12 00:00", "2027-05-20 23:59"))
    }

    @Test
    fun `test itinerary entirely after the plan recreates`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-06-01 00:00", "2027-06-05 23:59"))
    }

    @Test
    fun `test itinerary entirely before the plan recreates`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-04-01 00:00", "2027-04-05 23:59"))
    }

    @Test
    fun `test itinerary starting on the last plan day resumes`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-15 00:00", "2027-05-18 23:59"))
    }

    @Test
    fun `test itinerary starting the day after the plan ends recreates`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-05-16 00:00", "2027-05-18 23:59"))
    }

    @Test
    fun `test same single day resumes`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-10 23:59"))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-10 08:00", "2027-05-10 20:00"))
    }

    @Test
    fun `test missing sentinel falls back to segment min and max`() {
        val tl = timeline(
            plain("2027-05-12 10:00", "2027-05-12 12:00"),
            plain("2027-05-10 09:00", "2027-05-11 12:00"),
            plain("2027-05-14 09:00", "2027-05-15 12:00")
        )
        assertEquals(DayRange("2027-05-10", "2027-05-15"), TimelineResumePolicy.timelineDayRange(tl))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-15 00:00", "2027-05-16 00:00"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-05-16 00:00", "2027-05-17 00:00"))
    }

    @Test
    fun `test unparseable sentinel falls back to segments`() {
        val tl = timeline(
            sentinel("garbage", ""),
            plain("2027-05-10 09:00", "2027-05-12 12:00")
        )
        assertEquals(DayRange("2027-05-10", "2027-05-12"), TimelineResumePolicy.timelineDayRange(tl))
    }

    @Test
    fun `test half valid sentinel falls back to segments including its own valid start`() {
        val tl = timeline(
            sentinel("2027-05-10 00:00", "garbage"),
            plain("2027-06-01 09:00", "2027-06-03 12:00")
        )
        assertEquals(DayRange("2027-05-10", "2027-06-03"), TimelineResumePolicy.timelineDayRange(tl))
    }

    @Test
    fun `test sentinel wins over conflicting segments`() {
        val tl = timeline(
            sentinel("2027-05-10 00:00", "2027-05-12 23:59"),
            plain("2027-08-01 09:00", "2027-08-02 12:00")
        )
        assertEquals(DayRange("2027-05-10", "2027-05-12"), TimelineResumePolicy.timelineDayRange(tl))
        assertEquals(Decision.RECREATE, decide(tl, "2027-08-01 00:00", "2027-08-02 00:00"))
    }

    @Test
    fun `test plan without segments resumes`() {
        val tl = timeline()
        assertNull(TimelineResumePolicy.timelineDayRange(tl))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-10 00:00", "2027-05-12 00:00"))
    }

    @Test
    fun `test plan without trip profile resumes`() {
        val tl = Timeline()
        assertNull(TimelineResumePolicy.timelineDayRange(tl))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-10 00:00", "2027-05-12 00:00"))
    }

    @Test
    fun `test empty plan with only the sentinel and disjoint dates recreates`() {
        val tl = timeline(sentinel("2027-03-08 00:00", "2027-03-11 23:59"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-05-10 00:00", "2027-05-15 23:59"))
    }

    @Test
    fun `test empty plan with only the sentinel and overlapping dates resumes`() {
        val tl = timeline(sentinel("2027-05-08 00:00", "2027-05-11 23:59"))
        assertEquals(Decision.RESUME, decide(tl, "2027-05-10 00:00", "2027-05-15 23:59"))
    }

    @Test
    fun `test unparseable incoming range resumes`() {
        val tl = timeline(sentinel("2027-03-08 00:00", "2027-03-11 23:59"))
        assertEquals(Decision.RESUME, decide(tl, "", "garbage"))
        assertNull(TimelineResumePolicy.itineraryDayRange(itinerary("", "garbage")))
    }

    @Test
    fun `test day reduces every supported format to the same day`() {
        assertEquals("2027-05-10", TimelineResumePolicy.day("2027-05-10"))
        assertEquals("2027-05-10", TimelineResumePolicy.day("2027-05-10 08:30"))
        assertEquals("2027-05-10", TimelineResumePolicy.day("2027-05-10T08:30:00"))
        assertEquals("2027-05-10", TimelineResumePolicy.day("  2027-05-10 08:30  "))
        assertEquals("2027-05-10", TimelineResumePolicy.day("\n2027-05-10T08:30:00\t"))
    }

    @Test
    fun `test day rejects invalid values`() {
        assertNull(TimelineResumePolicy.day("2027-02-30"))
        assertNull(TimelineResumePolicy.day("2027-13-01"))
        assertNull(TimelineResumePolicy.day("2027-00-10"))
        assertNull(TimelineResumePolicy.day("2027-05-00"))
        assertNull(TimelineResumePolicy.day("27-05-10"))
        assertNull(TimelineResumePolicy.day("2027/05/10"))
        assertNull(TimelineResumePolicy.day(null))
        assertNull(TimelineResumePolicy.day(""))
        assertNull(TimelineResumePolicy.day("2027-05"))
        assertNull(TimelineResumePolicy.day("   "))
    }

    @Test
    fun `test day honours leap years`() {
        assertEquals("2028-02-29", TimelineResumePolicy.day("2028-02-29"))
        assertNull(TimelineResumePolicy.day("2027-02-29"))
        assertNull(TimelineResumePolicy.day("2100-02-29"))
        assertEquals("2000-02-29", TimelineResumePolicy.day("2000-02-29"))
    }

    @Test
    fun `test decisions do not depend on the device time zone`() {
        val tl = timeline(sentinel("2027-05-10 00:00", "2027-05-15 23:59"))
        listOf("Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC", "America/Los_Angeles").forEach { zone ->
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            assertEquals(zone, Decision.RESUME, decide(tl, "2027-05-15 23:30", "2027-05-18 00:00"))
            assertEquals(zone, Decision.RECREATE, decide(tl, "2027-05-16 00:00", "2027-05-18 00:00"))
            assertEquals(zone, DayRange("2027-05-10", "2027-05-15"), TimelineResumePolicy.timelineDayRange(tl))
        }
    }

    @Test
    fun `test day range prints start and end`() {
        assertEquals("2027-05-10..2027-05-15", DayRange("2027-05-10", "2027-05-15").toString())
    }

    @Test
    fun `test ios parity overlapping sentinel resumes`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-28"))
        assertEquals(Decision.RESUME, decide(tl, "2027-10-20", "2027-10-25"))
    }

    @Test
    fun `test ios parity disjoint after recreates`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-23"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-11-01", "2027-11-05"))
    }

    @Test
    fun `test ios parity disjoint before recreates`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-23"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-09-01", "2027-09-05"))
    }

    @Test
    fun `test ios parity single shared day resumes`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-21"))
        assertEquals(Decision.RESUME, decide(tl, "2027-10-21", "2027-10-21"))
    }

    @Test
    fun `test ios parity boundary day resumes and next day recreates`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-28"))
        assertEquals(Decision.RESUME, decide(tl, "2027-10-28", "2027-11-02"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-10-29", "2027-11-02"))
    }

    @Test
    fun `test ios parity no sentinel uses segments`() {
        val tl = timeline(plain("2027-10-21", "2027-10-28"))
        assertEquals(Decision.RESUME, decide(tl, "2027-10-27", "2027-11-02"))
    }

    @Test
    fun `test ios parity no segments resumes`() {
        assertEquals(Decision.RESUME, decide(timeline(), "2027-10-27", "2027-11-02"))
    }

    @Test
    fun `test ios parity unparseable sentinel falls back to segments`() {
        val tl = timeline(sentinel("garbage", "nope"), plain("2027-10-21", "2027-10-23"))
        assertEquals(Decision.RESUME, decide(tl, "2027-10-23", "2027-10-30"))
        assertEquals(Decision.RECREATE, decide(tl, "2027-10-24", "2027-10-30"))
    }

    @Test
    fun `test ios parity sentinel wins over conflicting segments`() {
        val tl = timeline(
            sentinel("2027-10-21", "2027-10-23"),
            plain("2027-11-01", "2027-11-10")
        )
        assertEquals(Decision.RECREATE, decide(tl, "2027-11-02", "2027-11-04"))
    }

    @Test
    fun `test ios parity unparseable incoming resumes`() {
        val tl = timeline(sentinel("2027-10-21", "2027-10-23"))
        assertEquals(Decision.RESUME, decide(tl, "", "garbage"))
    }
}
