package com.tripian.trpcore.domain

import com.tripian.trpcore.domain.model.PlaceSearchBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

/** Behaviour of [SearchAddress.restrictionOrNull]. */
class SearchAddressRestrictionTest {

    private val box = PlaceSearchBox(south = 0.0, west = 0.0, north = 1.0, east = 1.0)

    @Test
    fun nullBoxReturnsNullWithoutCallingBuilder() {
        var calls = 0
        val result = SearchAddress.restrictionOrNull<String>(null) { calls++; "x" }
        assertNull(result)
        assertEquals(0, calls)
    }

    @Test
    fun illegalArgumentFromBuilderReturnsNull() {
        val result = SearchAddress.restrictionOrNull<String>(box) { throw IllegalArgumentException("bad") }
        assertNull(result)
    }

    @Test
    fun successfulBuilderValueIsReturned() {
        val value = Any()
        assertSame(value, SearchAddress.restrictionOrNull(box) { value })
    }

    @Test
    fun illegalStateFromBuilderReturnsNull() {
        assertNull(SearchAddress.restrictionOrNull<String>(box) { throw IllegalStateException("bad") })
    }

    @Test
    fun kotlinCancellationIsRethrown() {
        assertThrows(CancellationException::class.java) {
            SearchAddress.restrictionOrNull<String>(box) { throw CancellationException("cancelled") }
        }
    }

    @Test
    fun errorsFromBuilderPropagate() {
        assertThrows(AssertionError::class.java) {
            SearchAddress.restrictionOrNull<String>(box) { throw AssertionError("bad") }
        }
    }
}
