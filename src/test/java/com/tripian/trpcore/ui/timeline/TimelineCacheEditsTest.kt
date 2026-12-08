package com.tripian.trpcore.ui.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [TimelineCacheEdits] on read-only Kotlin lists. */
class TimelineCacheEditsTest {

    @Test
    fun withoutIndexRemovesTheRightItemAndLeavesTheSourceUnchanged() {
        val source = listOf("a", "b")

        val result = TimelineCacheEdits.withoutIndex(source, 0)

        assertEquals(listOf("b"), result)
        assertEquals(listOf("a", "b"), source)
    }

    @Test
    fun withoutIndexRemovesTheLastItem() {
        assertEquals(listOf("a"), TimelineCacheEdits.withoutIndex(listOf("a", "b"), 1))
    }

    @Test
    fun withoutIndexOnSingleElementListGivesEmptyList() {
        val result = TimelineCacheEdits.withoutIndex(listOf("x"), 0)

        assertNotNull(result)
        assertTrue(result!!.isEmpty())
    }

    @Test
    fun withoutIndexOutOfRangeGivesNull() {
        assertNull(TimelineCacheEdits.withoutIndex(listOf("a", "b"), 2))
        assertNull(TimelineCacheEdits.withoutIndex(listOf("a", "b"), -1))
        assertNull(TimelineCacheEdits.withoutIndex(emptyList<String>(), 0))
    }

    @Test
    fun withoutMatchingRemovesAllMatchesAndLeavesTheSourceUnchanged() {
        val source = listOf(1, 2, 3, 4)

        val result = TimelineCacheEdits.withoutMatching(source) { it % 2 == 0 }

        assertEquals(listOf(1, 3), result)
        assertEquals(listOf(1, 2, 3, 4), source)
    }

    @Test
    fun withoutMatchingOnSingleElementListGivesEmptyList() {
        assertEquals(emptyList<Int>(), TimelineCacheEdits.withoutMatching(listOf(1)) { it == 1 })
    }

    @Test
    fun withoutMatchingGivesNullWhenNothingMatched() {
        assertNull(TimelineCacheEdits.withoutMatching(listOf(1, 2)) { it == 9 })
        assertNull(TimelineCacheEdits.withoutMatching(emptyList<Int>()) { true })
    }
}
