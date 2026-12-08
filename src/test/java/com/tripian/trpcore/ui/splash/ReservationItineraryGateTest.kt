package com.tripian.trpcore.ui.splash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReservationItineraryGateTest {

    @Test
    fun destinationsAllowOpeningWithoutStoredHash() {
        assertTrue(ReservationItineraryGate.canOpen(2, 0, null))
        assertTrue(ReservationItineraryGate.canOpen(1, 3, null))
    }

    @Test
    fun destinationsAllowOpeningWithStoredHash() {
        assertTrue(ReservationItineraryGate.canOpen(1, 3, "hash"))
    }

    @Test
    fun noDestinationsAndNoActivitiesBlocksEvenWithHash() {
        assertFalse(ReservationItineraryGate.canOpen(0, 0, "hash"))
    }

    @Test
    fun noDestinationsWithActivitiesAndNullHashBlocks() {
        assertFalse(ReservationItineraryGate.canOpen(0, 2, null))
    }

    @Test
    fun noDestinationsWithActivitiesAndBlankHashBlocks() {
        assertFalse(ReservationItineraryGate.canOpen(0, 2, ""))
        assertFalse(ReservationItineraryGate.canOpen(0, 2, "   "))
    }

    @Test
    fun noDestinationsWithActivitiesAndStoredHashOpens() {
        assertTrue(ReservationItineraryGate.canOpen(0, 2, "hash"))
    }
}
