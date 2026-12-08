package com.tripian.trpcore.ui.timeline.activity

import org.junit.Assert.assertEquals
import org.junit.Test

class DayAvailabilityClassifierTest {

    private val day = "2026-06-15"

    @Test
    fun plannedDayIsAlreadyPlanned() {
        assertEquals(
            DayAvailability.ALREADY_PLANNED,
            DayAvailabilityClassifier.classify(day, setOf(day), setOf(day))
        )
    }

    @Test
    fun plannedDayWinsOverMissingAvailability() {
        assertEquals(
            DayAvailability.ALREADY_PLANNED,
            DayAvailabilityClassifier.classify(day, setOf(day), setOf("2026-06-16"))
        )
    }

    @Test
    fun dayMissingFromAvailabilityHasNoAvailability() {
        assertEquals(
            DayAvailability.NO_AVAILABILITY,
            DayAvailabilityClassifier.classify(day, emptySet(), setOf("2026-06-16"))
        )
    }

    @Test
    fun emptyAvailabilitySetMeansNoAvailability() {
        assertEquals(
            DayAvailability.NO_AVAILABILITY,
            DayAvailabilityClassifier.classify(day, emptySet(), emptySet())
        )
    }

    @Test
    fun dayInAvailabilityIsAvailable() {
        assertEquals(DayAvailability.AVAILABLE, DayAvailabilityClassifier.classify(day, emptySet(), setOf(day)))
    }

    @Test
    fun nullAvailabilityTreatsEveryDayAsAvailable() {
        assertEquals(DayAvailability.AVAILABLE, DayAvailabilityClassifier.classify(day, emptySet(), null))
    }
}
