package com.tripian.trpcore.domain.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Test

class StepRouteInfoRoundedUpTest {

    private fun driving(seconds: Double) =
        StepRouteInfo(distanceMeters = 10_000.0, durationSeconds = seconds, isWalking = false, toStepId = 1)

    private fun walking(meters: Double) =
        StepRouteInfo(distanceMeters = meters, durationSeconds = 0.0, isWalking = true, toStepId = 1)

    @Test
    fun drivingFractionalMinuteRoundsUp() {
        assertEquals(6, driving(301.0).durationMinutesRoundedUp)
        assertEquals(5, driving(301.0).durationMinutes)
    }

    @Test
    fun drivingExactMinuteDoesNotRoundUp() {
        assertEquals(5, driving(300.0).durationMinutesRoundedUp)
    }

    @Test
    fun drivingIsAtLeastOneMinute() {
        assertEquals(1, driving(0.0).durationMinutesRoundedUp)
    }

    @Test
    fun shortWalkRoundsUpWalkingHeuristic() {
        assertEquals(7, walking(550.0).durationMinutesRoundedUp)
        assertEquals(6, walking(550.0).durationMinutes)
    }

    @Test
    fun veryShortWalkIsAtLeastOneMinute() {
        assertEquals(2, walking(1.0).durationMinutesRoundedUp)
    }

    @Test
    fun longWalkUsesRouteDuration() {
        val route = StepRouteInfo(distanceMeters = 2500.0, durationSeconds = 1330.0, isWalking = true, toStepId = 1)
        assertEquals(23, route.durationMinutesRoundedUp)
    }
}
