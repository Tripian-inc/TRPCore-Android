package com.tripian.trpcore.domain.model.timeline

import java.io.Serializable
import kotlin.math.ceil

/**
 * StepRouteInfo
 * Holds route information between two points (starting point or steps)
 *
 * @param distanceMeters Distance in meters from Mapbox API
 * @param durationSeconds Duration in seconds from Mapbox API
 * @param isWalking True when the leg was routed on foot (walking distance < 1.5km); false when routed by car
 * @param fromStepId Source step ID (null if starting from accommodation/city center)
 * @param toStepId Destination step ID
 * @param encodedGeometry Leg shape as a precision-6 encoded polyline, for drawing on the map
 * @param isEstimated True when distance and duration are straight-line estimates because no route was returned
 */
data class StepRouteInfo(
    val distanceMeters: Double,
    val durationSeconds: Double,
    val isWalking: Boolean,
    val fromStepId: Int? = null,
    val toStepId: Int,
    val encodedGeometry: String? = null,
    val isEstimated: Boolean = false
) : Serializable {

    companion object {
        const val WALKING_THRESHOLD_METERS = 1500.0

        /** Walking speed assumption: ~5 km/h = ~12 min/km. */
        private const val WALKING_MINUTES_PER_KM = 12.0
    }

    /**
     * Distance in kilometers, minimum 0.1 km
     */
    val distanceKm: Double
        get() = (distanceMeters / 1000.0).coerceAtLeast(0.1)

    /**
     * Duration in minutes
     * For walking < 2km, uses heuristic calculation (12 min/km)
     * Otherwise uses Mapbox duration
     */
    val durationMinutes: Int
        get() = if (isWalking && distanceKm < 2.0) {
            (distanceKm * WALKING_MINUTES_PER_KM).toInt().coerceAtLeast(1)
        } else {
            (durationSeconds / 60).toInt().coerceAtLeast(1)
        }

    /** [durationMinutes] with the same walking heuristic, rounded up instead of truncated. */
    val durationMinutesRoundedUp: Int
        get() = if (isWalking && distanceKm < 2.0) {
            ceil(distanceKm * WALKING_MINUTES_PER_KM).toInt().coerceAtLeast(1)
        } else {
            ceil(durationSeconds / 60).toInt().coerceAtLeast(1)
        }

    /**
     * Formatted distance string (e.g., "1,5" for Turkish locale)
     * Returns only the number part for use in format string
     */
    val formattedDistanceValue: String
        get() = String.format(java.util.Locale.getDefault(), "%.1f", distanceKm)

    /**
     * Format route info using the provided format string.
     * Format should be like "%d min (%@ km)" where:
     * - %d is replaced with minutes (integer)
     * - %@ is replaced with distance in km (decimal)
     *
     * @param format The format string from language key
     * @return Formatted route info string (e.g., "5 min (1,2 km)")
     */
    fun formatWithTemplate(format: String): String {
        return format
            .replace("%d", durationMinutes.toString())
            .replace("%@", formattedDistanceValue)
    }
}
