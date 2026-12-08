package com.tripian.trpcore.domain.model.timeline

import com.tripian.one.api.pois.model.Coordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import java.util.Date

class PlannedTimeSlotSerializationTest {

    private fun roundTrip(value: Serializable): Serializable {
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { o -> o.writeObject(value) } }
        return ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() as Serializable }
    }

    @Test
    fun timeSlotsByDaySurviveSerializationRoundTrip() {
        val withCoordinate = PlannedTimeSlot("segment-1", "Museum", Date(1000), Date(5000), coord(41.0, 29.0))
        val withoutCoordinate = PlannedTimeSlot("step-2", "Lunch", Date(6000), Date(9000))
        val original = mapOf(
            "2026-12-01" to listOf(withCoordinate, withoutCoordinate),
            "2026-12-02" to emptyList()
        )

        val restored = roundTrip(original.toSerializableTimeSlotsByDay()).asTimeSlotsByDay()

        assertEquals(original.keys, restored.keys)
        val slots = restored["2026-12-01"]!!
        assertEquals(listOf("segment-1", "step-2"), slots.map { it.id })
        assertEquals(listOf("Museum", "Lunch"), slots.map { it.title })
        assertEquals(withCoordinate.start, slots[0].start)
        assertEquals(withCoordinate.end, slots[0].end)
        assertEquals(41.0, slots[0].coordinate!!.lat, 0.0)
        assertEquals(29.0, slots[0].coordinate!!.lng, 0.0)
        assertNull(slots[1].coordinate)
        assertTrue(restored["2026-12-02"]!!.isEmpty())
    }

    @Test
    fun absentExtraReadsAsEmptyMap() {
        val none: Serializable? = null
        assertTrue(none.asTimeSlotsByDay().isEmpty())
    }

    @Test
    fun thirtyDaysOfTenSlotsStayUnderTwoHundredKilobytes() {
        val byDay = (1..30).associate { day ->
            "2026-12-%02d".format(day) to (1..10).map { n ->
                PlannedTimeSlot(
                    "segment-%08d-%02d-%02d".format(day * 1000 + n, day, n).take(20),
                    "Activity title number %02d at venue %02d xx".format(n, day).take(40),
                    Date(1_700_000_000_000L + n * 3_600_000L),
                    Date(1_700_000_000_000L + n * 3_600_000L + 1_800_000L),
                    coord(41.0 + n * 0.001, 29.0 + day * 0.001)
                )
            }
        }
        val size = ByteArrayOutputStream().also { ObjectOutputStream(it).use { o -> o.writeObject(byDay.toSerializableTimeSlotsByDay()) } }.size()
        println("SNAPSHOT_BYTES=$size")
        assertTrue("size $size", size < 200 * 1024)
    }

    private fun coord(lat: Double, lng: Double) = Coordinate().also { it.lat = lat; it.lng = lng }
}
