package com.tripian.trpcore.domain.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Latitude/longitude rectangle used as the strict area of an address search. */
data class PlaceSearchBox(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    /** A corner of the box as a latitude/longitude pair. */
    internal data class Corner(val latitude: Double, val longitude: Double)

    /** The (south, west) corner handed to map SDKs as the south-west bound. */
    internal val southWest: Corner get() = Corner(latitude = south, longitude = west)

    /** The (north, east) corner handed to map SDKs as the north-east bound. */
    internal val northEast: Corner get() = Corner(latitude = north, longitude = east)

    companion object {
        const val PADDING_KM = 0.0
        const val CENTER_FALLBACK_KM = 50.0
        private const val KM_PER_DEGREE = 111.0
        private const val MIN_COS_LATITUDE = 0.01
        private const val BOUNDARY_SIZE = 4
        private const val MAX_LATITUDE = 90.0
        private const val MAX_LONGITUDE = 180.0
        private const val FULL_CIRCLE = 360.0

        /**
         * The city's search area grown by [PADDING_KM] on every side, with south <= north.
         * [boundary] is the city's [south, north, west, east]. Its longitudes are read as the shorter arc
         * between them, so west > east means the box crosses the 180th meridian; the pair -180/180 covers
         * every longitude. When the boundary has fewer than four values, a non-finite value, a value
         * outside the latitude/longitude range or no area, the box is the city center grown by
         * [CENTER_FALLBACK_KM], under the same checks; a valid boundary with no area and no usable center
         * is itself grown by [CENTER_FALLBACK_KM]. Returns null when neither is usable, so a zero-area box
         * is never returned.
         */
        fun expanded(boundary: List<Double>?, centerLat: Double?, centerLng: Double?): PlaceSearchBox? {
            val boundaryBox = fromBoundary(boundary)
            if (boundaryBox != null && boundaryBox.hasArea) return boundaryBox.padded(PADDING_KM)
            fromCenter(centerLat, centerLng)?.let { return it.padded(CENTER_FALLBACK_KM) }
            return boundaryBox?.padded(CENTER_FALLBACK_KM)
        }

        private fun fromBoundary(boundary: List<Double>?): PlaceSearchBox? {
            if (boundary == null || boundary.size < BOUNDARY_SIZE) return null
            val (first, second, third, fourth) = boundary
            if (!allFinite(first, second, third, fourth)) return null
            if (!isLatitude(first) || !isLatitude(second) || !isLongitude(third) || !isLongitude(fourth)) return null
            if (abs(fourth - third) == FULL_CIRCLE) {
                return PlaceSearchBox(south = min(first, second), west = -MAX_LONGITUDE, north = max(first, second), east = MAX_LONGITUDE)
            }
            val eastwardSpan = (fourth - third).mod(FULL_CIRCLE)
            val west = if (eastwardSpan <= MAX_LONGITUDE) third else fourth
            val east = if (eastwardSpan <= MAX_LONGITUDE) fourth else third
            return PlaceSearchBox(
                south = min(first, second),
                west = normalizeAntimeridian(west),
                north = max(first, second),
                east = normalizeAntimeridian(east)
            )
        }

        private fun isLatitude(value: Double): Boolean = value in -MAX_LATITUDE..MAX_LATITUDE

        private fun isLongitude(value: Double): Boolean = value in -MAX_LONGITUDE..MAX_LONGITUDE

        private fun normalizeAntimeridian(longitude: Double): Double =
            if (longitude == MAX_LONGITUDE) -MAX_LONGITUDE else longitude

        private fun wrapLongitude(longitude: Double): Double =
            if (isLongitude(longitude)) longitude else (longitude + MAX_LONGITUDE).mod(FULL_CIRCLE) - MAX_LONGITUDE

        private fun fromCenter(centerLat: Double?, centerLng: Double?): PlaceSearchBox? {
            if (centerLat == null || centerLng == null || !allFinite(centerLat, centerLng)) return null
            if (!isLatitude(centerLat) || !isLongitude(centerLng)) return null
            return PlaceSearchBox(south = centerLat, west = centerLng, north = centerLat, east = centerLng)
        }

        private fun allFinite(vararg values: Double): Boolean = values.all { it.isFinite() }
    }

    /** Longitudinal width in degrees; a box with west > east crosses the 180th meridian. */
    private val longitudeSpan: Double
        get() = if (west <= east) east - west else east - west + FULL_CIRCLE

    /** True when the box spans a positive latitude and longitude range. */
    internal val hasArea: Boolean
        get() = north > south && longitudeSpan > 0.0

    /**
     * This box grown by [km] on every side. Latitudes are clamped to ±90 and longitudes wrapped into ±180;
     * when the grown width exceeds 180 degrees the box spans every longitude (west = -180, east = 180).
     */
    fun padded(km: Double): PlaceSearchBox {
        val midLatitudeRadians = Math.toRadians((south + north) / 2)
        val latPad = km / KM_PER_DEGREE
        val lngPad = km / (KM_PER_DEGREE * max(cos(midLatitudeRadians), MIN_COS_LATITUDE))
        val paddedSouth = (south - latPad).coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        val paddedNorth = (north + latPad).coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        if (longitudeSpan + 2 * lngPad > MAX_LONGITUDE) {
            return PlaceSearchBox(south = paddedSouth, west = -MAX_LONGITUDE, north = paddedNorth, east = MAX_LONGITUDE)
        }
        return PlaceSearchBox(
            south = paddedSouth,
            west = wrapLongitude(west - lngPad),
            north = paddedNorth,
            east = wrapLongitude(east + lngPad)
        )
    }
}
