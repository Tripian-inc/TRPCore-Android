package com.tripian.trpcore.domain

import com.google.android.libraries.places.api.model.AutocompleteSessionToken
import com.google.android.libraries.places.api.model.RectangularBounds
import com.tripian.trpcore.domain.model.PlaceSearchBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.nextDown

/** [SearchAddress.predictionRequests] request construction with real Places request classes. */
class SearchAddressRequestTest {

    private val token = AutocompleteSessionToken.newInstance()
    private val box = PlaceSearchBox.expanded(listOf(21.00333, 21.22368, -86.97879, -86.71992), null, null)!!

    @Test
    fun validBoxRestrictsBothRequestsToTheSameBounds() {
        val requests = SearchAddress.predictionRequests(box, "hotel", token)
        val expected = SearchAddress.latLngBounds(box)

        listOf(requests.lodging, requests.general).forEach {
            val restriction = it.locationRestriction as RectangularBounds
            assertEquals(expected.southwest, restriction.southwest)
            assertEquals(expected.northeast, restriction.northeast)
        }
    }

    @Test
    fun nullBoxLeavesRequestsUnrestricted() {
        val requests = SearchAddress.predictionRequests(null, "hotel", token)
        assertNull(requests.lodging.locationRestriction)
        assertNull(requests.general.locationRestriction)
    }

    @Test
    fun reversedLatitudeBoxLeavesRequestsUnrestricted() {
        val reversed = PlaceSearchBox(south = 22.0, west = 10.0, north = 21.0, east = 11.0)
        val requests = SearchAddress.predictionRequests(reversed, "hotel", token)
        assertNull(requests.lodging.locationRestriction)
        assertNull(requests.general.locationRestriction)
    }

    @Test
    fun queryAndTokenAreCarriedOnBothRequests() {
        val requests = SearchAddress.predictionRequests(box, "cancun", token)
        listOf(requests.lodging, requests.general).forEach {
            assertEquals("cancun", it.query)
            assertSame(token, it.sessionToken)
        }
    }

    @Test
    fun onlyTheLodgingRequestFiltersByType() {
        val requests = SearchAddress.predictionRequests(box, "hotel", token)
        assertEquals(listOf("lodging"), requests.lodging.typesFilter)
        assertTrue(requests.general.typesFilter.isEmpty())
    }

    @Test
    fun crossingBoxRestrictsBothRequestsWithWestGreaterThanEast() {
        val crossing = PlaceSearchBox.expanded(listOf(0.0, 1.0, 179.8, 179.9), null, null)!!.padded(50.0)
        val requests = SearchAddress.predictionRequests(crossing, "hotel", token)
        val restrictions = listOf(requests.lodging, requests.general).map { it.locationRestriction as RectangularBounds }
        restrictions.forEach {
            assertEquals(179.3495, it.southwest.longitude, 1e-3)
            assertEquals(-179.6495, it.northeast.longitude, 1e-3)
            assertTrue(it.southwest.longitude > it.northeast.longitude)
        }
        assertEquals(restrictions[0].southwest, restrictions[1].southwest)
        assertEquals(restrictions[0].northeast, restrictions[1].northeast)
    }

    @Test
    fun fullLongitudeBoxIsNotCollapsedToZeroWidth() {
        val full = PlaceSearchBox.expanded(listOf(0.0, 1.0, -180.0, 180.0), null, null)!!
        val requests = SearchAddress.predictionRequests(full, "hotel", token)
        listOf(requests.lodging, requests.general).forEach {
            val restriction = it.locationRestriction as RectangularBounds
            assertEquals(-180.0, restriction.southwest.longitude, 0.0)
            assertEquals(180.0.nextDown(), restriction.northeast.longitude, 0.0)
        }
    }
}
