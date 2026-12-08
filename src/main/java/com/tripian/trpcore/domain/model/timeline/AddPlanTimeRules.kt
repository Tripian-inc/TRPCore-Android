package com.tripian.trpcore.domain.model.timeline

import com.tripian.trpcore.util.CityTimeZones
import java.util.Calendar
import java.util.Date

/** Outcome of re-validating the chosen start/end times after the plan day changes. */
sealed class DayChangeTimeResult {

    /** The "HH:mm" times stay selected and now apply to the new day. */
    data class Kept(val startTime: String?, val endTime: String?) : DayChangeTimeResult()

    /** The start fell before the new day's earliest selectable time; the times return to the form's initial state. */
    object Reset : DayChangeTimeResult()
}

/**
 * Time rules of the Smart Recommendations "time and travelers" step. Times are "HH:mm"
 * on the selected day, and [now] is the current time in the selected city's timezone
 * (see [CityTimeZones.nowInCity]).
 */
object AddPlanTimeRules {

    /**
     * Re-validates [startTime]/[endTime] against [newDay]: the start must be after the
     * picker floor ([CityTimeZones.minSelectableTimeRounded]) of the new day.
     */
    fun onDayChange(newDay: Date, startTime: String?, endTime: String?, now: Calendar): DayChangeTimeResult {
        val startMinutes = CityTimeZones.minutesOf(startTime)
            ?: return DayChangeTimeResult.Kept(startTime, endTime)
        val floorMinutes = CityTimeZones.minutesOf(CityTimeZones.minSelectableTimeRounded(newDay, now))
            ?: return DayChangeTimeResult.Kept(startTime, endTime)
        return if (startMinutes <= floorMinutes) {
            DayChangeTimeResult.Reset
        } else {
            DayChangeTimeResult.Kept(startTime, endTime)
        }
    }

    /** True when [startTime] on [day] is already in the past for the city clock [now]. */
    fun isStartInPast(day: Date?, startTime: String?, now: Calendar): Boolean {
        day ?: return false
        return CityTimeZones.isTimeSlotInPast(day, startTime, now)
    }
}
