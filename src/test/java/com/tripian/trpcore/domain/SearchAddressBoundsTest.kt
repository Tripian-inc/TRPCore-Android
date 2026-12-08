package com.tripian.trpcore.domain

import com.google.android.gms.maps.model.LatLng
import com.tripian.trpcore.domain.model.PlaceSearchBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.max

/** [SearchAddress.latLngBounds] mapping of expanded boundaries onto Places SDK bounds. */
class SearchAddressBoundsTest {

    private val tol = 1e-9
    private val cancun = listOf(21.00333, 21.22368, -86.97879, -86.71992)
    private val cancunReversed = listOf(21.22368, 21.00333, -86.71992, -86.97879)

    @Test
    fun cancunBoundsMatchTheCityBoxCorners() {
        val bounds = SearchAddress.latLngBounds(PlaceSearchBox.expanded(cancun, null, null)!!)

        assertEquals(21.00333, bounds.southwest.latitude, tol)
        assertEquals(-86.97879, bounds.southwest.longitude, tol)
        assertEquals(21.22368, bounds.northeast.latitude, tol)
        assertEquals(-86.71992, bounds.northeast.longitude, tol)
    }

    @Test
    fun paddedCancunBoundsMatchIndependentlyPaddedCorners() {
        val south = 21.00333
        val north = 21.22368
        val west = -86.97879
        val east = -86.71992
        val latPad = 50.0 / 111.0
        val lngPad = 50.0 / (111.0 * max(cos(Math.toRadians((south + north) / 2)), 0.01))

        val bounds = SearchAddress.latLngBounds(PlaceSearchBox.expanded(cancun, null, null)!!.padded(50.0))

        assertEquals(south - latPad, bounds.southwest.latitude, tol)
        assertEquals(west - lngPad, bounds.southwest.longitude, tol)
        assertEquals(north + latPad, bounds.northeast.latitude, tol)
        assertEquals(east + lngPad, bounds.northeast.longitude, tol)
    }

    @Test
    fun reversedCancunInputYieldsIdenticalBounds() {
        val expected = SearchAddress.latLngBounds(PlaceSearchBox.expanded(cancun, null, null)!!)
        val actual = SearchAddress.latLngBounds(PlaceSearchBox.expanded(cancunReversed, null, null)!!)

        assertEquals(expected.southwest.latitude, actual.southwest.latitude, tol)
        assertEquals(expected.southwest.longitude, actual.southwest.longitude, tol)
        assertEquals(expected.northeast.latitude, actual.northeast.latitude, tol)
        assertEquals(expected.northeast.longitude, actual.northeast.longitude, tol)
    }

    @Test
    fun directlyConstructedReversedBoxIsRejectedByRestriction() {
        val reversed = PlaceSearchBox(south = 22.0, west = -87.0, north = 21.0, east = -86.0)
        assertNull(SearchAddress.restrictionOrNull(reversed, SearchAddress.Companion::latLngBounds))
    }

    @Test
    fun crossingBoxYieldsBoundsCrossingTheAntimeridian() {
        val bounds = SearchAddress.latLngBounds(PlaceSearchBox.expanded(listOf(-17.0, -16.0, 177.0, -178.0), null, null)!!)

        assertTrue(bounds.southwest.longitude > bounds.northeast.longitude)
        assertTrue(bounds.contains(LatLng(-16.5, 179.5)))
        assertTrue(bounds.contains(LatLng(-16.5, -179.5)))
        assertFalse(bounds.contains(LatLng(-16.5, 0.0)))
    }

    @Test
    fun allLongitudesBoxIsNotCollapsedToZeroWidth() {
        val bounds = SearchAddress.latLngBounds(PlaceSearchBox(south = 80.0, west = -180.0, north = 89.0, east = 180.0))

        assertTrue(bounds.contains(LatLng(85.0, 0.0)))
        assertTrue(bounds.contains(LatLng(85.0, 179.9)))
        assertTrue(bounds.contains(LatLng(85.0, -179.9)))
        assertTrue(bounds.contains(LatLng(85.0, 180.0)))
        assertFalse(bounds.contains(LatLng(0.0, 0.0)))
    }

    @Test
    fun allLongitudesBoxFromPaddingKeepsFullWidth() {
        val box = PlaceSearchBox(south = 89.5, west = -150.0, north = 89.9, east = 150.0).padded(50.0)
        val bounds = SearchAddress.latLngBounds(box)

        assertTrue(bounds.contains(LatLng(89.9, 0.0)))
        assertTrue(bounds.contains(LatLng(89.9, 179.9)))
        assertTrue(bounds.contains(LatLng(89.9, -179.9)))
    }

    @Test
    fun reversedLatitudeBoxIsRejectedByRestrictionWithRealBounds() {
        val reversed = PlaceSearchBox(south = 22.0, west = 10.0, north = 21.0, east = 11.0)
        assertNull(SearchAddress.restrictionOrNull(reversed, SearchAddress.Companion::latLngBounds))
    }
}
