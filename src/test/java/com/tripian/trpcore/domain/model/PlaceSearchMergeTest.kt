package com.tripian.trpcore.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class PlaceSearchMergeTest {

    private fun place(id: String?): PlaceAutocomplete = PlaceAutocomplete().also { it.placeId = id }

    private fun ids(list: List<PlaceAutocomplete>) = list.map { it.placeId?.toString() }

    @Test
    fun lodgingComesFirstThenGeneral() {
        val merged = PlaceSearchMerge.merge(
            Result.success(listOf(place("a"), place("b"))),
            Result.success(listOf(place("c"), place("d")))
        )
        assertEquals(listOf("a", "b", "c", "d"), ids(merged))
    }

    @Test
    fun generalDuplicatesOfLodgingAreDropped() {
        val merged = PlaceSearchMerge.merge(
            Result.success(listOf(place("a"), place("b"))),
            Result.success(listOf(place("b"), place("c")))
        )
        assertEquals(listOf("a", "b", "c"), ids(merged))
    }

    @Test
    fun duplicatesInsideGeneralAreCollapsed() {
        val merged = PlaceSearchMerge.merge(
            Result.success(listOf(place("a"))),
            Result.success(listOf(place("c"), place("c"), place("a")))
        )
        assertEquals(listOf("a", "c"), ids(merged))
    }

    @Test
    fun lodgingItemKeepsItsInstanceWhenDuplicated() {
        val lodgingItem = place("a")
        val merged = PlaceSearchMerge.merge(Result.success(listOf(lodgingItem)), Result.success(listOf(place("a"))))
        assertEquals(1, merged.size)
        assertSame(lodgingItem, merged[0])
    }

    @Test
    fun nullPlaceIdsAreAlwaysKept() {
        val merged = PlaceSearchMerge.merge(
            Result.success(listOf(place(null))),
            Result.success(listOf(place(null), place("x")))
        )
        assertEquals(listOf(null, null, "x"), ids(merged))
    }

    @Test
    fun resultIsNotCapped() {
        val many = (1..30).map { place("g$it") }
        val merged = PlaceSearchMerge.merge(Result.success((1..10).map { place("l$it") }), Result.success(many))
        assertEquals(40, merged.size)
    }

    @Test
    fun failedLodgingReturnsGeneral() {
        val merged = PlaceSearchMerge.merge(Result.failure(RuntimeException("l")), Result.success(listOf(place("g"))))
        assertEquals(listOf("g"), ids(merged))
    }

    @Test
    fun failedGeneralReturnsLodging() {
        val merged = PlaceSearchMerge.merge(Result.success(listOf(place("l"))), Result.failure(RuntimeException("g")))
        assertEquals(listOf("l"), ids(merged))
    }

    @Test
    fun bothFailingThrowsGeneralException() {
        val general = IllegalStateException("general")
        try {
            PlaceSearchMerge.merge(Result.failure(RuntimeException("lodging")), Result.failure(general))
            fail("expected exception")
        } catch (e: Throwable) {
            assertSame(general, e)
        }
    }
}
