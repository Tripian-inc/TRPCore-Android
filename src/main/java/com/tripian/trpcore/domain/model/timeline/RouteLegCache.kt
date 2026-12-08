package com.tripian.trpcore.domain.model.timeline

import com.tripian.one.api.pois.model.Coordinate
import java.util.concurrent.ConcurrentHashMap

/**
 * Travel minutes of route legs already fetched, keyed by their exact end points. A leg's
 * travel time does not depend on the chosen hour, so one instance serves a whole
 * time-selection session.
 */
class RouteLegCache {

    private data class Leg(val fromLat: Double, val fromLng: Double, val toLat: Double, val toLng: Double)

    private val minutesByLeg = ConcurrentHashMap<Leg, Int>()

    /** Cached travel minutes from [from] to [to], or null when that leg was not fetched yet. */
    fun minutes(from: Coordinate, to: Coordinate): Int? = minutesByLeg[legOf(from, to)]

    fun put(from: Coordinate, to: Coordinate, minutes: Int) {
        minutesByLeg[legOf(from, to)] = minutes
    }

    fun clear() {
        minutesByLeg.clear()
    }

    private fun legOf(from: Coordinate, to: Coordinate) = Leg(from.lat, from.lng, to.lat, to.lng)
}
