package com.tripian.trpcore.ui.splash

/**
 * Decides whether the itinerary built from host reservations can open the timeline.
 *
 * Without any destination a new timeline cannot be created, so the itinerary is only usable
 * when a stored trip is resumed; otherwise the caller falls back to the trip list.
 */
internal object ReservationItineraryGate {

    fun canOpen(destinationCount: Int, activityCount: Int, storedTripHash: String?): Boolean = when {
        destinationCount > 0 -> true
        activityCount == 0 -> false
        else -> !storedTripHash.isNullOrBlank()
    }
}
