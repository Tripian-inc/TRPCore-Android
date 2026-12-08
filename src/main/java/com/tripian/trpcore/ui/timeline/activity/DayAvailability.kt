package com.tripian.trpcore.ui.timeline.activity

/** Why a trip day can or cannot be picked in the activity time selection sheet. */
enum class DayAvailability { AVAILABLE, ALREADY_PLANNED, NO_AVAILABILITY }

/** Classifies trip days for the activity time selection sheet. */
object DayAvailabilityClassifier {

    /**
     * @param dayKey the day as "yyyy-MM-dd".
     * @param plannedDays days that already hold the activity; they win over missing availability.
     * @param availableDays days with schedule slots, or null while every day counts as available.
     */
    fun classify(dayKey: String, plannedDays: Set<String>, availableDays: Set<String>?): DayAvailability =
        when {
            dayKey in plannedDays -> DayAvailability.ALREADY_PLANNED
            availableDays != null && dayKey !in availableDays -> DayAvailability.NO_AVAILABILITY
            else -> DayAvailability.AVAILABLE
        }
}
