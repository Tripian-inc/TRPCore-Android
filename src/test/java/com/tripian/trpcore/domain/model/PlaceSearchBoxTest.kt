package com.tripian.trpcore.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos

class PlaceSearchBoxTest {

    private val tol = 1e-9
    private val latPad = 50.0 / 111.0

    private fun grown(boundary: List<Double>): PlaceSearchBox =
        PlaceSearchBox.expanded(boundary, null, null)!!.padded(50.0)

    @Test
    fun equatorBoundaryIsPaddedSymmetrically() {
        val box = grown(listOf(-1.0, 1.0, -2.0, 2.0))
        val lngPad = 50.0 / 111.0
        assertEquals(-1.0 - latPad, box.south, tol)
        assertEquals(1.0 + latPad, box.north, tol)
        assertEquals(-2.0 - lngPad, box.west, 1e-6)
        assertEquals(2.0 + lngPad, box.east, 1e-6)
    }

    @Test
    fun longitudePaddingGrowsWithLatitude() {
        val box = PlaceSearchBox(south = 60.0, west = 10.0, north = 60.0, east = 10.0).padded(50.0)
        val lngPad = 50.0 / (111.0 * cos(Math.toRadians(60.0)))
        assertEquals(10.0 - lngPad, box.west, 1e-9)
        assertEquals(10.0 + lngPad, box.east, 1e-9)
        assertEquals(60.0 - latPad, box.south, tol)
        assertEquals(60.0 + latPad, box.north, tol)
    }

    @Test
    fun nearPoleCosineIsFlooredAtOneHundredth() {
        val box = PlaceSearchBox(south = 89.99, west = 0.0, north = 89.99, east = 0.0).padded(50.0)
        val lngPad = 50.0 / (111.0 * 0.01)
        assertEquals(-lngPad, box.west, 1e-9)
        assertEquals(lngPad, box.east, 1e-9)
    }

    @Test
    fun latitudeIsClampedAtPoles() {
        val box = grown(listOf(-89.9, 89.9, 0.0, 10.0))
        assertEquals(-90.0, box.south, tol)
        assertEquals(90.0, box.north, tol)
    }

    @Test
    fun boxCrossingAntimeridianWrapsAroundIt() {
        val box = grown(listOf(0.0, 1.0, -179.9, 179.9))
        assertEquals(179.4495324, box.west, 1e-6)
        assertEquals(-179.4495324, box.east, 1e-6)
    }

    @Test
    fun centerFallbackBuildsBoxAroundCenter() {
        val box = PlaceSearchBox.expanded(null, 0.0, 10.0)!!
        val lngPad = 50.0 / 111.0
        assertEquals(-latPad, box.south, tol)
        assertEquals(latPad, box.north, tol)
        assertEquals(10.0 - lngPad, box.west, 1e-6)
        assertEquals(10.0 + lngPad, box.east, 1e-6)
    }

    @Test
    fun shortBoundaryFallsBackToCenter() {
        val box = PlaceSearchBox.expanded(listOf(1.0, 2.0), 0.0, 10.0)
        assertNotNull(box)
        assertEquals(-latPad, box!!.south, tol)
    }

    @Test
    fun boundaryWinsOverCenter() {
        val box = PlaceSearchBox.expanded(listOf(10.0, 20.0, 30.0, 40.0), 0.0, 0.0)!!
        assertEquals(10.0, box.south, tol)
        assertEquals(20.0, box.north, tol)
        assertEquals(30.0, box.west, tol)
        assertEquals(40.0, box.east, tol)
    }

    @Test
    fun noBoundaryAndNoCenterIsNull() {
        assertNull(PlaceSearchBox.expanded(null, null, null))
        assertNull(PlaceSearchBox.expanded(null, 1.0, null))
        assertNull(PlaceSearchBox.expanded(listOf(1.0), null, 5.0))
    }
}
