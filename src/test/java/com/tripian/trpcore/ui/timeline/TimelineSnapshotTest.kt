package com.tripian.trpcore.ui.timeline

import com.google.gson.Gson
import com.tripian.one.api.cities.model.City
import com.tripian.one.api.timeline.model.Timeline
import com.tripian.one.api.timeline.model.TimelinePlan
import com.tripian.one.api.timeline.model.TimelineProfile
import com.tripian.one.api.timeline.model.TimelineSegment
import com.tripian.one.api.timeline.model.TimelineSegmentAdditionalData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins that [withDetachedProfile] deep-copies the trip profile only and shares plans and city. */
class TimelineSnapshotTest {

    private fun timeline() = Timeline().apply {
        id = 11
        tripHash = "trip-hash-fake"
        tripType = 2
        city = Gson().fromJson("{\"id\":3}", City::class.java)
        plans = listOf(TimelinePlan().apply { id = "plan-fake" })
        tripProfile = TimelineProfile().apply {
            segments = listOf(
                TimelineSegment().apply {
                    title = "first"
                    cityId = null
                    dayIds = listOf(1, 2)
                    additionalData = TimelineSegmentAdditionalData().apply {
                        activityId = "act-fake"
                        reviewCount = 42
                        isNoLocation = true
                    }
                }
            )
        }
    }

    private fun Timeline.firstSegment() = tripProfile!!.segments!!.first()

    @Test
    fun `test withDetachedProfile copy edits leave the original untouched`() {
        val original = timeline()

        val copy = original.withDetachedProfile()
        copy.firstSegment().cityId = 9
        copy.firstSegment().title = "changed"
        copy.firstSegment().additionalData!!.activityId = "changed-act"

        assertNotSame(original, copy)
        assertNotSame(original.tripProfile, copy.tripProfile)
        assertNotSame(original.firstSegment(), copy.firstSegment())
        assertNull(original.firstSegment().cityId)
        assertEquals("first", original.firstSegment().title)
        assertEquals("act-fake", original.firstSegment().additionalData!!.activityId)
    }

    @Test
    fun `test withDetachedProfile original edits leave the copy untouched`() {
        val original = timeline()

        val copy = original.withDetachedProfile()
        original.firstSegment().cityId = 5
        original.firstSegment().additionalData!!.activityId = "changed-act"

        assertNull(copy.firstSegment().cityId)
        assertEquals("act-fake", copy.firstSegment().additionalData!!.activityId)
    }

    @Test
    fun `test withDetachedProfile preserves values and null fields`() {
        val copy = timeline().withDetachedProfile()
        val segment = copy.firstSegment()

        assertEquals(11, copy.id)
        assertEquals("trip-hash-fake", copy.tripHash)
        assertEquals(2, copy.tripType)
        assertEquals(listOf(1, 2), segment.dayIds)
        assertNull(segment.cityId)
        assertNull(segment.startDate)
    }

    @Test
    fun `test withDetachedProfile keeps null profile and null plans`() {
        val copy = Timeline().apply { tripHash = "trip-hash-fake" }.withDetachedProfile()

        assertNull(copy.tripProfile)
        assertNull(copy.plans)
        assertNull(copy.city)
    }

    @Test
    fun `test withDetachedProfile keeps SerializedName fields of the segment tree`() {
        val additional = timeline().withDetachedProfile().firstSegment().additionalData!!

        assertEquals(42, additional.reviewCount)
        assertTrue(additional.isNoLocation)
    }

    @Test
    fun `test withDetachedProfile shares plans and city by reference`() {
        val original = timeline()

        val copy = original.withDetachedProfile()

        assertSame(original.plans, copy.plans)
        assertSame(original.plans!!.first(), copy.plans!!.first())
        assertSame(original.city, copy.city)
    }
}
