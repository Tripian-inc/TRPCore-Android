package com.tripian.trpcore.util

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * The single rule for an item whose duration is unknown: its end is missing or falls in
 * the same minute as its start. Such an item is a point in time; it is sent with
 * end = start, shown with its start only and treated as an instant by overlap checks.
 */
object TimeSpanRule {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MINUTES_PER_HOUR = 60
    private const val HOURS_PER_DAY = 24
    private const val MINUTES_PER_DAY = 24 * 60L
    private const val LAST_MINUTE_OF_DAY = 24 * 60 - 1
    private const val HOUR_MINUTE_LENGTH = 5
    private val HOUR_MINUTE = Regex("""(\d{2}):(\d{2})""")
    private val DATE_TIME = Regex("""^\s*(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})""")

    fun isUnknownDuration(startMillis: Long, endMillis: Long?): Boolean =
        endMillis == null || minuteOf(startMillis) == minuteOf(endMillis)

    fun isUnknownDuration(start: Date, end: Date?): Boolean =
        isUnknownDuration(start.time, end?.time)

    /** Text form for same-format values ("HH:mm" or "yyyy-MM-dd HH:mm"): a blank end or one equal to the start. */
    fun isUnknownDuration(startText: String, endText: String?): Boolean =
        endText.isNullOrBlank() || endText == startText

    /** "start - end", or [startText] alone when the duration is unknown. */
    fun label(startText: String, endText: String?): String =
        if (isUnknownDuration(startText, endText)) startText else "$startText - $endText"

    /** [label] of [start] and [end] formatted with [format]. */
    fun label(start: Date, end: Date?, format: DateFormat): String =
        label(format.format(start), end?.takeUnless { isUnknownDuration(start, it) }?.let(format::format))

    /** The end to send for an item starting at [start]: [end] when present, otherwise [start] itself. */
    fun endOrStart(start: String, end: String?): String =
        end?.takeIf { it.isNotBlank() } ?: start

    fun endOrStart(start: Date, end: Date?): Date = end ?: start

    /**
     * Whole minutes from [startDateTime] to [endDateTime] ("yyyy-MM-dd HH:mm[:ss]" or ISO with "T"),
     * computed from the wall-clock fields alone, so the device time zone and DST never shift it.
     * Null when either value cannot be parsed or the duration is unknown or negative.
     */
    fun knownMinutes(startDateTime: String?, endDateTime: String?): Int? {
        val start = wallClockMinuteOf(startDateTime) ?: return null
        val end = wallClockMinuteOf(endDateTime) ?: return null
        return (end - start).takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    }

    /**
     * The "HH:mm" end for an item moved to [newStartTime] ("HH:mm") without a picked end:
     * min(start + [minutes], 23:59) on the same day, so a 23:59 start stays a point.
     * Returns [newStartTime] when [minutes] is unknown or the start cannot be parsed.
     */
    fun endKeepingDuration(minutes: Int?, newStartTime: String): String {
        if (minutes == null || minutes <= 0) return newStartTime
        val startMinute = minuteOfDay(newStartTime) ?: return newStartTime
        val endMinute = minOf(startMinute.toLong() + minutes, LAST_MINUTE_OF_DAY.toLong()).toInt()
        return String.format(Locale.US, "%02d:%02d", endMinute / MINUTES_PER_HOUR, endMinute % MINUTES_PER_HOUR)
    }

    /**
     * Overlap with point semantics. Two spans overlap as open intervals; a point overlaps a
     * span covering it as [start, end) and another point in the same minute.
     */
    fun overlaps(aStart: Date, aEnd: Date, bStart: Date, bEnd: Date): Boolean {
        val aIsPoint = isUnknownDuration(aStart, aEnd)
        val bIsPoint = isUnknownDuration(bStart, bEnd)
        return when {
            aIsPoint && bIsPoint -> minuteOf(aStart.time) == minuteOf(bStart.time)
            aIsPoint -> covers(bStart, bEnd, aStart)
            bIsPoint -> covers(aStart, aEnd, bStart)
            else -> aStart.before(bEnd) && bStart.before(aEnd)
        }
    }

    private fun covers(start: Date, end: Date, instant: Date): Boolean =
        !instant.before(start) && instant.before(end)

    private fun minuteOf(millis: Long): Long = millis.floorDiv(MILLIS_PER_MINUTE)

    private fun minuteOfDay(time: String): Int? {
        val match = HOUR_MINUTE.matchEntire(time.take(HOUR_MINUTE_LENGTH)) ?: return null
        val (hour, minute) = match.destructured.toList().map(String::toInt)
        if (hour >= HOURS_PER_DAY || minute >= MINUTES_PER_HOUR) return null
        return hour * MINUTES_PER_HOUR + minute
    }

    private fun wallClockMinuteOf(dateTime: String?): Long? {
        val match = DATE_TIME.find(dateTime ?: return null) ?: return null
        val (year, month, day, hour, minute) = match.destructured.toList().map(String::toInt)
        if (month !in 1..12 || day !in 1..31 || hour >= HOURS_PER_DAY || minute >= MINUTES_PER_HOUR) return null
        return epochDay(year, month, day) * MINUTES_PER_DAY + hour * MINUTES_PER_HOUR + minute
    }

    /** Days since 1970-01-01 in the proleptic Gregorian calendar. */
    private fun epochDay(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = y.floorDiv(400L)
        val yearOfEra = y - era * 400
        val shiftedMonth = (month + 9) % 12
        val dayOfYear = (153 * shiftedMonth + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097 + dayOfEra - 719_468
    }
}
