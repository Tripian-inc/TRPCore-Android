package com.tripian.trpcore.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Boundary ordering and non-finite input handling of [PlaceSearchBox.expanded]. */
class PlaceSearchBoxOrderingTest {

    private val tol = 1e-9
    private val latPad = PlaceSearchBox.CENTER_FALLBACK_KM / 111.0
    private val ordered = listOf(40.0, 41.0, 28.0, 29.0)

    private fun assertSameBox(expected: PlaceSearchBox, actual: PlaceSearchBox?) {
        assertNotNull(actual)
        assertEquals(expected.south, actual!!.south, tol)
        assertEquals(expected.north, actual.north, tol)
        assertEquals(expected.west, actual.west, tol)
        assertEquals(expected.east, actual.east, tol)
    }

    @Test
    fun reversedLatitudeProducesSameBoxAsOrderedInput() {
        val expected = PlaceSearchBox.expanded(ordered, null, null)!!
        assertSameBox(expected, PlaceSearchBox.expanded(listOf(41.0, 40.0, 28.0, 29.0), null, null))
    }

    @Test
    fun reversedLongitudeProducesSameBoxAsOrderedInput() {
        val expected = PlaceSearchBox.expanded(ordered, null, null)!!
        assertSameBox(expected, PlaceSearchBox.expanded(listOf(40.0, 41.0, 29.0, 28.0), null, null))
    }

    @Test
    fun bothPairsReversedProduceSameBoxAsOrderedInput() {
        val expected = PlaceSearchBox.expanded(ordered, null, null)!!
        assertSameBox(expected, PlaceSearchBox.expanded(listOf(41.0, 40.0, 29.0, 28.0), null, null))
    }

    @Test
    fun nanInBoundaryFallsBackToCenter() {
        val box = PlaceSearchBox.expanded(listOf(40.0, Double.NaN, 28.0, 29.0), 10.0, 20.0)!!
        assertEquals(10.0 - latPad, box.south, tol)
        assertEquals(10.0 + latPad, box.north, tol)
    }

    @Test
    fun positiveInfinityInBoundaryFallsBackToCenter() {
        val box = PlaceSearchBox.expanded(listOf(40.0, 41.0, 28.0, Double.POSITIVE_INFINITY), 10.0, 20.0)!!
        assertEquals(10.0 + latPad, box.north, tol)
    }

    @Test
    fun negativeInfinityInBoundaryFallsBackToCenter() {
        val box = PlaceSearchBox.expanded(listOf(Double.NEGATIVE_INFINITY, 41.0, 28.0, 29.0), 10.0, 20.0)!!
        assertEquals(10.0 - latPad, box.south, tol)
    }

    @Test
    fun nanBoundaryWithoutCenterIsNull() {
        assertNull(PlaceSearchBox.expanded(listOf(Double.NaN, 41.0, 28.0, 29.0), null, null))
    }

    @Test
    fun nonFiniteCenterWithoutBoundaryIsNull() {
        assertNull(PlaceSearchBox.expanded(null, Double.NaN, 20.0))
        assertNull(PlaceSearchBox.expanded(null, 10.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun nonFiniteBoundaryAndNonFiniteCenterIsNull() {
        assertNull(PlaceSearchBox.expanded(listOf(Double.NaN, 1.0, 2.0, 3.0), Double.NaN, Double.NaN))
    }

    @Test
    fun emptyBoundaryFallsBackToCenter() {
        assertNotNull(PlaceSearchBox.expanded(emptyList(), 10.0, 20.0))
        assertNull(PlaceSearchBox.expanded(emptyList(), null, null))
    }

    @Test
    fun nonFiniteValueBeyondFirstFourIsIgnored() {
        val box = PlaceSearchBox.expanded(ordered + Double.NaN, 1.0, 1.0)!!
        assertEquals(40.0, box.south, tol)
    }
}
