package com.tripian.trpcore.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.nextDown

/** Shorter-arc longitude reading, 180th meridian crossing and wrapping of [PlaceSearchBox.expanded]. */
class PlaceSearchBoxMeridianTest {

    private val tol = 1e-9
    private val latPad = 50.0 / 111.0

    private fun grown(boundary: List<Double>): PlaceSearchBox =
        PlaceSearchBox.expanded(boundary, null, null)!!.padded(50.0)

    private fun lngPad(south: Double, north: Double): Double =
        50.0 / (111.0 * max(cos(Math.toRadians((south + north) / 2)), 0.01))

    private fun centerBox(lat: Double, lng: Double): PlaceSearchBox = PlaceSearchBox(lat, lng, lat, lng).padded(PlaceSearchBox.CENTER_FALLBACK_KM)

    private fun assertBox(box: PlaceSearchBox?, south: Double, west: Double, north: Double, east: Double) {
        assertNotNull(box)
        assertEquals(south, box!!.south, tol)
        assertEquals(west, box.west, tol)
        assertEquals(north, box.north, tol)
        assertEquals(east, box.east, tol)
    }

    @Test
    fun crossingBoxKeepsWestGreaterThanEast() {
        val pad = lngPad(-17.0, -16.0)
        val box = grown(listOf(-17.0, -16.0, 177.0, -178.0))
        assertBox(box, -17.0 - latPad, 177.0 - pad, -16.0 + latPad, -178.0 + pad)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun reversedCrossingBoxEqualsOrderedCrossingBox() {
        val ordered = PlaceSearchBox.expanded(listOf(-17.0, -16.0, 177.0, -178.0), null, null)!!
        val reversed = PlaceSearchBox.expanded(listOf(-16.0, -17.0, -178.0, 177.0), null, null)
        assertBox(reversed, ordered.south, ordered.west, ordered.north, ordered.east)
    }

    @Test
    fun reversedCancunEqualsOrderedCancun() {
        val ordered = PlaceSearchBox.expanded(listOf(21.00333, 21.22368, -86.97879, -86.71992), null, null)!!
        val reversed = PlaceSearchBox.expanded(listOf(21.22368, 21.00333, -86.71992, -86.97879), null, null)
        assertBox(reversed, ordered.south, ordered.west, ordered.north, ordered.east)
    }

    @Test
    fun spanOfExactly180CoversAllLongitudesAfterPadding() {
        val box = grown(listOf(0.0, 1.0, -90.0, 90.0))
        assertBox(box, -0.4504504505, -180.0, 1.4504504505, 180.0)
    }

    @Test
    fun spanOf180EndingAt180CoversAllLongitudesAfterPadding() {
        val box = grown(listOf(0.0, 1.0, 0.0, 180.0))
        assertBox(box, -0.4504504505, -180.0, 1.4504504505, 180.0)
    }

    @Test
    fun eastLongitudeOf180IsNormalizedToMinus180() {
        val box = grown(listOf(0.0, 1.0, 170.0, 180.0))
        assertBox(box, -0.4504504505, 169.5495323971, 1.4504504505, -179.5495323971)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun westLongitudeOf180IsNormalizedToMinus180() {
        val box = grown(listOf(0.0, 1.0, 180.0, -170.0))
        assertBox(box, -0.4504504505, 179.5495323971, 1.4504504505, -169.5495323971)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun spanJustOver180CoversAllLongitudesAfterPadding() {
        val box = grown(listOf(0.0, 1.0, -90.0, 90.5))
        assertBox(box, -0.4504504505, -180.0, 1.4504504505, 180.0)
    }

    @Test
    fun spanOver180IsReadWestwardFromTheSecondLongitude() {
        val box = grown(listOf(0.0, 1.0, -90.0, 100.0))
        assertBox(box, -0.4504504505, 99.5495323971, 1.4504504505, -89.5495323971)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun paddedWidthJustBelow180KeepsTheBox() {
        val box = grown(listOf(0.0, 1.0, -89.549, 89.549))
        assertBox(box, -0.4504504505, -89.9994676029, 1.4504504505, 89.9994676029)
    }

    @Test
    fun paddedWidthOfExactly180KeepsTheBox() {
        val box = PlaceSearchBox(south = 0.0, west = -90.0, north = 1.0, east = 90.0).padded(0.0)
        assertBox(box, 0.0, -90.0, 1.0, 90.0)
    }

    @Test
    fun boxNearPositiveMeridianWrapsEastEdge() {
        val p = lngPad(0.0, 1.0)
        val box = grown(listOf(0.0, 1.0, 179.8, 179.9))
        assertBox(box, 0.0 - latPad, 179.8 - p, 1.0 + latPad, 179.9 + p - 360.0)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun boxNearNegativeMeridianWrapsWestEdge() {
        val p = lngPad(0.0, 1.0)
        val box = grown(listOf(0.0, 1.0, -179.9, -179.8))
        assertBox(box, 0.0 - latPad, -179.9 - p + 360.0, 1.0 + latPad, -179.8 + p)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun highLatitudeBoxPadIsCappedAndStaysBelowFullCircle() {
        val box = grown(listOf(89.5, 89.9, 0.0, 10.0))
        assertNotNull(box)
        assertEquals(0.0 - 45.045045045045, box!!.west, 1e-6)
        assertEquals(10.0 + 45.045045045045, box.east, 1e-6)
        assertEquals(90.0, box.north, tol)
    }

    @Test
    fun paddedSpanReaching360CoversAllLongitudes() {
        val box = PlaceSearchBox(south = 89.5, west = -150.0, north = 89.9, east = 150.0).padded(50.0)
        assertEquals(-180.0, box.west, tol)
        assertEquals(180.0, box.east, tol)
        assertEquals(90.0, box.north, tol)
    }

    @Test
    fun paddedCrossingSpanReaching360CoversAllLongitudes() {
        val box = PlaceSearchBox(south = 89.5, west = -10.0, north = 89.9, east = -20.0).padded(50.0)
        assertEquals(-180.0, box.west, tol)
        assertEquals(180.0, box.east, tol)
    }

    @Test
    fun paddedSpanOver180BelowFullCircleCoversAllLongitudes() {
        val box = PlaceSearchBox(south = 89.5, west = -100.0, north = 89.9, east = 100.0).padded(50.0)
        assertEquals(-180.0, box.west, tol)
        assertEquals(180.0, box.east, tol)
    }

    @Test
    fun widestEastwardSpanAtEquatorStaysBelowFullCircle() {
        val box = grown(listOf(0.0, 1.0, -179.0, 179.0))
        assertNotNull(box)
        assertTrue(box!!.west > box.east)
    }

    @Test
    fun latitudeOutOfRangeFallsBackToCenter() {
        listOf(91.0, -91.0).forEach { lat ->
            val box = PlaceSearchBox.expanded(listOf(lat, 10.0, 0.0, 1.0), 5.0, 6.0)
            assertEquals(centerBox(5.0, 6.0), box)
            assertNull(PlaceSearchBox.expanded(listOf(lat, 10.0, 0.0, 1.0), null, null))
        }
    }

    @Test
    fun longitudeOutOfRangeFallsBackToCenter() {
        listOf(181.0, -181.0).forEach { lng ->
            val box = PlaceSearchBox.expanded(listOf(0.0, 1.0, 0.0, lng), 5.0, 6.0)
            assertEquals(centerBox(5.0, 6.0), box)
            assertNull(PlaceSearchBox.expanded(listOf(0.0, 1.0, lng, 0.0), null, null))
        }
    }

    @Test
    fun fullLongitudePairCoversAllLongitudesInBothOrders() {
        listOf(listOf(0.0, 1.0, -180.0, 180.0), listOf(0.0, 1.0, 180.0, -180.0)).forEach {
            assertBox(grown(it), 0.0 - latPad, -180.0, 1.0 + latPad, 180.0)
        }
    }

    @Test
    fun spanOfExactly180CoversAllLongitudesAfterPaddingInEitherOrder() {
        assertBox(grown(listOf(10.0, 11.0, 0.0, 180.0)), 9.5495495495, -180.0, 11.4504504505, 180.0)
        assertBox(grown(listOf(11.0, 10.0, 180.0, 0.0)), 9.5495495495, -180.0, 11.4504504505, 180.0)
        assertBox(grown(listOf(10.0, 11.0, 90.0, -90.0)), 9.5495495495, -180.0, 11.4504504505, 180.0)
    }

    @Test
    fun longitudesOneUlpApartFormATinyBoxNotAWorldWideOne() {
        val box = grown(listOf(0.0, 1.0, 10.0, 10.0.nextDown()))
        val p = lngPad(0.0, 1.0)
        assertEquals(10.0 - p, box.west, 1e-6)
        assertEquals(10.0 + p, box.east, 1e-6)
        assertTrue(box.west < box.east)
        assertTrue(box.east - box.west < 1.0)
    }

    @Test
    fun centerLatitudeOutsideRangeIsRejected() {
        assertNull(PlaceSearchBox.expanded(null, 91.0, 10.0))
        assertNull(PlaceSearchBox.expanded(null, -91.0, 10.0))
    }

    @Test
    fun centerLongitudeOutsideRangeIsRejected() {
        assertNull(PlaceSearchBox.expanded(null, 10.0, 180.5))
        assertNull(PlaceSearchBox.expanded(null, 10.0, -181.0))
    }

    @Test
    fun centerOnTheRangeLimitsStillProducesABox() {
        assertNotNull(PlaceSearchBox.expanded(null, 90.0, 180.0))
        assertNotNull(PlaceSearchBox.expanded(null, -90.0, -180.0))
    }

    @Test
    fun invalidBoundaryAndInvalidCenterGiveNull() {
        assertNull(PlaceSearchBox.expanded(listOf(95.0, 10.0, 0.0, 1.0), 91.0, 10.0))
    }

    @Test
    fun invalidBoundaryWithValidCenterUsesTheCenterBox() {
        val box = PlaceSearchBox.expanded(listOf(95.0, 10.0, 0.0, 1.0), 5.0, 6.0)
        assertEquals(centerBox(5.0, 6.0), box)
    }

    @Test
    fun validBoundaryPassesThroughUnpadded() {
        assertBox(PlaceSearchBox.expanded(listOf(21.00333, 21.22368, -86.97879, -86.71992), null, null), 21.00333, -86.97879, 21.22368, -86.71992)
    }

    @Test
    fun reversedBoundaryPassesThroughAsTheSameUnpaddedBox() {
        assertBox(PlaceSearchBox.expanded(listOf(21.22368, 21.00333, -86.71992, -86.97879), null, null), 21.00333, -86.97879, 21.22368, -86.71992)
    }

    @Test
    fun crossingBoundaryPassesThroughUnpaddedWithWestGreaterThanEast() {
        val box = PlaceSearchBox.expanded(listOf(-17.0, -16.0, 177.0, -178.0), null, null)
        assertBox(box, -17.0, 177.0, -16.0, -178.0)
    }

    @Test
    fun fullLongitudePairIsUnpaddedAndSpansAllLongitudes() {
        assertBox(PlaceSearchBox.expanded(listOf(0.0, 1.0, 180.0, -180.0), null, null), 0.0, -180.0, 1.0, 180.0)
    }

    @Test
    fun centerFallbackIsGrownByFiftyKilometres() {
        val box = PlaceSearchBox.expanded(null, 5.0, 6.0)!!
        assertEquals(centerBox(5.0, 6.0), box)
        assertTrue(box.north > box.south)
        assertTrue(box.east > box.west)
        assertEquals(5.0 - 50.0 / 111.0, box.south, tol)
        assertEquals(5.0 + 50.0 / 111.0, box.north, tol)
    }

    @Test
    fun validBoundaryWithPaddingZeroIsSentExactlyAsItsNormalisedForm() {
        val boundary = listOf(21.22368, 21.00333, -86.71992, -86.97879)
        val box = PlaceSearchBox.expanded(boundary, 1.0, 2.0)!!
        assertEquals(PlaceSearchBox(south = 21.00333, west = -86.97879, north = 21.22368, east = -86.71992), box)
        assertEquals(0.0, PlaceSearchBox.PADDING_KM, 0.0)
    }

    @Test
    fun zeroLatitudeAreaBoundarySpanning180WithoutCenterIsPaddedToAllLongitudes() {
        val box = PlaceSearchBox.expanded(listOf(10.0, 10.0, 90.0, -90.0), null, null)
        assertBox(box, 10.0 - latPad, -180.0, 10.0 + latPad, 180.0)
    }

    @Test
    fun zeroAreaBoundaryWithoutCenterIsGrownByTheCenterFallback() {
        assertEquals(
            PlaceSearchBox(10.0, 20.0, 10.0, 30.0).padded(PlaceSearchBox.CENTER_FALLBACK_KM),
            PlaceSearchBox.expanded(listOf(10.0, 10.0, 20.0, 30.0), null, null)
        )
        assertEquals(
            PlaceSearchBox(10.0, 20.0, 11.0, 20.0).padded(PlaceSearchBox.CENTER_FALLBACK_KM),
            PlaceSearchBox.expanded(listOf(10.0, 11.0, 20.0, 20.0), null, null)
        )
    }

    @Test
    fun pointBoundaryWithoutCenterEqualsThePointPaddedByFiftyKilometres() {
        assertEquals(centerBox(10.0, 20.0), PlaceSearchBox.expanded(listOf(10.0, 10.0, 20.0, 20.0), null, null))
    }

    @Test
    fun invalidBoundaryWithoutCenterGivesNull() {
        assertNull(PlaceSearchBox.expanded(listOf(95.0, 95.0, 20.0, 20.0), null, null))
        assertNull(PlaceSearchBox.expanded(listOf(10.0, 10.0, 200.0, 20.0), null, null))
        assertNull(PlaceSearchBox.expanded(listOf(10.0, Double.NaN, 20.0, 20.0), null, null))
        assertNull(PlaceSearchBox.expanded(listOf(10.0, 10.0), null, null))
    }

    @Test
    fun missingBoundaryAndMissingCenterGiveNull() {
        assertNull(PlaceSearchBox.expanded(null, null, null))
    }

    @Test
    fun zeroAreaBoundaryWithCenterUsesTheCenterBox() {
        assertEquals(centerBox(5.0, 6.0), PlaceSearchBox.expanded(listOf(10.0, 10.0, 20.0, 30.0), 5.0, 6.0))
    }
}
