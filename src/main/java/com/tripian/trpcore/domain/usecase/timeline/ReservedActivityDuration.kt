package com.tripian.trpcore.domain.usecase.timeline

import com.tripian.trpcore.util.TimeSpanRule

/**
 * Duration rule for timed reserved activities. A missing or non-positive duration is
 * unknown: the segment is stored with end = start (see [com.tripian.trpcore.util.TimeSpanRule]).
 */
object ReservedActivityDuration {

    /** The activity's duration in whole minutes, or null when it is missing or not positive. */
    fun knownMinutes(duration: Double?): Int? =
        duration?.takeIf { it > 0 }?.toInt()

    /**
     * The "HH:mm" end of an activity starting at [startTime] ("HH:mm") with [duration] minutes:
     * min(start + duration, 23:59) on the same day. Null when the duration is unknown.
     */
    fun endTime(startTime: String, duration: Double?): String? =
        knownMinutes(duration)?.let { TimeSpanRule.endKeepingDuration(it, startTime) }
}
