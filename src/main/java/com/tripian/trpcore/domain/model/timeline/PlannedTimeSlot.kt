package com.tripian.trpcore.domain.model.timeline

import com.tripian.one.api.pois.model.Coordinate
import java.io.Serializable
import java.util.Date

/**
 * A timed item already on a day of the timeline, as seen by the add-time schedule check.
 *
 * @param id stable key of the row within its day ("segment-<index>" or "step-<id>").
 * @param coordinate null when the row has no usable location.
 */
data class PlannedTimeSlot(
    val id: String,
    val title: String,
    val start: Date,
    val end: Date,
    val coordinate: Coordinate? = null
) : Serializable

/** Serializable form of a day → time slots map, for passing through Bundle / Intent extras. */
typealias TimeSlotsByDay = HashMap<String, ArrayList<PlannedTimeSlot>>

fun Map<String, List<PlannedTimeSlot>>.toSerializableTimeSlotsByDay(): TimeSlotsByDay {
    val result = TimeSlotsByDay()
    forEach { (day, slots) -> result[day] = ArrayList(slots) }
    return result
}

/** Reads back a map written by [toSerializableTimeSlotsByDay]; empty when the extra is absent. */
@Suppress("UNCHECKED_CAST")
fun Serializable?.asTimeSlotsByDay(): Map<String, List<PlannedTimeSlot>> =
    (this as? HashMap<String, ArrayList<PlannedTimeSlot>>)?.mapValues { it.value.toList() } ?: emptyMap()
