package com.tripian.trpcore.util

import com.tripian.one.api.timeline.model.SegmentType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeletedActivitiesStoreTest {

    private lateinit var storage: MutableMap<String, String>
    private lateinit var preferences: Preferences

    @Before
    fun setUp() {
        storage = mutableMapOf()
        preferences = mockk(relaxed = true)
        every { preferences.getString(any()) } answers { storage[firstArg()] }
        every { preferences.setString(any(), any()) } answers { storage[firstArg()] = secondArg() }
    }

    @Test
    fun withAddedKeepsEntriesAndIgnoresBlanks() {
        val result = DeletedActivitiesStore.withAdded(setOf("1"), listOf("15423_7", "", "  ", "4695"))
        assertEquals(setOf("1", "15423_7", "4695"), result)
    }

    @Test
    fun entryForKeepsTheProvider() {
        assertEquals("15423_7", DeletedActivitiesStore.entryFor("C_15423_15_28", 7))
    }

    @Test
    fun entryForWithoutProviderIsTheBareBase() {
        assertEquals("15423", DeletedActivitiesStore.entryFor("C_15423_15_28", null))
        assertEquals("15423", DeletedActivitiesStore.entryFor("C_15423_15_28", 0))
    }

    @Test
    fun entryForBlankIdIsNull() {
        assertNull(DeletedActivitiesStore.entryFor(null, 7))
        assertNull(DeletedActivitiesStore.entryFor("  ", 7))
    }

    @Test
    fun providerIdOfReadsTheProviderSuffix() {
        assertEquals(7, DeletedActivitiesStore.providerIdOf("15423_7"))
        assertNull(DeletedActivitiesStore.providerIdOf("15423"))
    }

    @Test
    fun withRemovedDropsBothBareAndProviderForms() {
        assertEquals(setOf("1"), DeletedActivitiesStore.withRemoved(setOf("15423", "15423_7", "1"), "C_15423_15_28"))
    }

    @Test
    fun withRemovedMatchesAnyIdForm() {
        assertEquals(emptySet<String>(), DeletedActivitiesStore.withRemoved(setOf("15423"), "C_15423_15_28"))
    }

    @Test
    fun withRemovedDropsProductTypeVariant() {
        assertEquals(setOf("1"), DeletedActivitiesStore.withRemoved(setOf("4695¬TKT", "1"), "4695"))
    }

    @Test
    fun withRemovedKeepsSetForUnknownOrNullId() {
        val current = setOf("1", "2")
        assertEquals(current, DeletedActivitiesStore.withRemoved(current, "999"))
        assertEquals(current, DeletedActivitiesStore.withRemoved(current, null))
    }

    @Test
    fun decodeEncodeRoundTripAndTolerateJunk() {
        assertEquals(setOf("1", "2"), DeletedActivitiesStore.decode(" 1, ,2,"))
        assertEquals(emptySet<String>(), DeletedActivitiesStore.decode(null))
        assertEquals(setOf("a", "b"), DeletedActivitiesStore.decode(DeletedActivitiesStore.encode(setOf("a", "b"))))
    }

    @Test
    fun excludedEntriesIsUnionOfFavoritesAndDeleted() {
        assertEquals(setOf("1", "2", "3_7"), DeletedActivitiesStore.excludedEntries(setOf("1", "2"), setOf("2", "3_7")))
    }

    @Test
    fun bookedSegmentRecordsNothing() {
        assertTrue(DeletedActivitiesStore.recordableEntries(SegmentType.BOOKED_ACTIVITY, listOf(DeletedActivitiesStore.Candidate("C_1_2")), emptySet()).isEmpty())
    }

    @Test
    fun reservedSegmentIsRecorded() {
        assertEquals(
            setOf("1"),
            DeletedActivitiesStore.recordableEntries(SegmentType.RESERVED_ACTIVITY, listOf(DeletedActivitiesStore.Candidate("C_1_2")), emptySet())
        )
    }

    @Test
    fun itineraryActivityIsRecordedWithItsProvider() {
        assertEquals(
            setOf("15423_15"),
            DeletedActivitiesStore.recordableEntries(
                "itinerary",
                listOf(DeletedActivitiesStore.Candidate("C_15423_15_28", 15), DeletedActivitiesStore.Candidate(null)),
                emptySet()
            )
        )
    }

    @Test
    fun candidatesMatchingBookedKeysAreNotRecorded() {
        assertEquals(
            setOf("2"),
            DeletedActivitiesStore.recordableEntries(
                "itinerary",
                listOf(DeletedActivitiesStore.Candidate("C_1_15", 15), DeletedActivitiesStore.Candidate("2")),
                setOf("1")
            )
        )
    }

    @Test
    fun addedIdsArePersistedAndReadBack() {
        DeletedActivitiesStore.addDeleted(preferences, "hashA", listOf("15423_7", "4695"))
        assertEquals(setOf("15423_7", "4695"), DeletedActivitiesStore.deletedEntries(preferences, "hashA"))
        assertTrue(storage.containsKey("deleted_timeline_activities_hashA"))
    }

    @Test
    fun removeDeletedAllowsReAdding() {
        DeletedActivitiesStore.addDeleted(preferences, "hashA", listOf("15423", "4695"))
        DeletedActivitiesStore.removeDeleted(preferences, "hashA", "C_15423_15_28")
        assertEquals(setOf("4695"), DeletedActivitiesStore.deletedEntries(preferences, "hashA"))
    }

    @Test
    fun differentTripHashesAreIndependent() {
        DeletedActivitiesStore.addDeleted(preferences, "hashA", listOf("1"))
        DeletedActivitiesStore.addDeleted(preferences, "hashB", listOf("2"))
        assertEquals(setOf("1"), DeletedActivitiesStore.deletedEntries(preferences, "hashA"))
        assertEquals(setOf("2"), DeletedActivitiesStore.deletedEntries(preferences, "hashB"))
    }

    @Test
    fun deletedAndRemovedFavoritesUseSeparateKeys() {
        DeletedActivitiesStore.addDeleted(preferences, "hashA", listOf("1"))
        assertFalse(storage.containsKey("removed_saved_plans_hashA"))
        assertEquals(emptySet<String>(), RemovedFavoritesStore.removedBaseIds(preferences, "hashA"))

        RemovedFavoritesStore.addRemoved(preferences, "hashA", "2")
        assertEquals(setOf("1"), DeletedActivitiesStore.deletedEntries(preferences, "hashA"))
        assertEquals(
            setOf("1", "2"),
            DeletedActivitiesStore.excludedEntries(
                RemovedFavoritesStore.removedBaseIds(preferences, "hashA"),
                DeletedActivitiesStore.deletedEntries(preferences, "hashA")
            )
        )
    }

    @Test
    fun blankTripHashNeverReadsOrWrites() {
        DeletedActivitiesStore.addDeleted(preferences, " ", listOf("1"))
        DeletedActivitiesStore.removeDeleted(preferences, "", "1")
        assertEquals(emptySet<String>(), DeletedActivitiesStore.deletedEntries(preferences, ""))
        assertTrue(storage.isEmpty())
        io.mockk.verify(exactly = 0) { preferences.getString(any()) }
        io.mockk.verify(exactly = 0) { preferences.setString(any(), any()) }
    }
}
