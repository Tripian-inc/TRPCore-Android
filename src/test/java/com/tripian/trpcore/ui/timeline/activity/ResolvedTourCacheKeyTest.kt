package com.tripian.trpcore.ui.timeline.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResolvedTourCacheKeyTest {

    @Test
    fun keyJoinsProviderAndProductId() {
        assertEquals("5:abc", resolvedTourCacheKey(5, "abc"))
    }

    @Test
    fun productIdIsTrimmed() {
        assertEquals("5:abc", resolvedTourCacheKey(5, " abc "))
    }

    @Test
    fun zeroProviderYieldsNull() {
        assertNull(resolvedTourCacheKey(0, "abc"))
    }

    @Test
    fun negativeProviderYieldsNull() {
        assertNull(resolvedTourCacheKey(-1, "abc"))
    }

    @Test
    fun emptyProductIdYieldsNull() {
        assertNull(resolvedTourCacheKey(5, ""))
    }

    @Test
    fun blankProductIdYieldsNull() {
        assertNull(resolvedTourCacheKey(5, "  "))
    }

    @Test
    fun nullProductIdYieldsNull() {
        assertNull(resolvedTourCacheKey(5, null))
    }

    @Test
    fun differentProviderOrProductGiveDifferentKeys() {
        assertNotEquals(resolvedTourCacheKey(5, "a"), resolvedTourCacheKey(6, "a"))
        assertNotEquals(resolvedTourCacheKey(5, "a"), resolvedTourCacheKey(5, "b"))
    }
}
