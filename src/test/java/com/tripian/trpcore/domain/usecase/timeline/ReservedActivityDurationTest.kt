package com.tripian.trpcore.domain.usecase.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReservedActivityDurationTest {

    @Test
    fun nullDurationIsUnknown() {
        assertNull(ReservedActivityDuration.knownMinutes(null))
    }

    @Test
    fun zeroDurationIsUnknown() {
        assertNull(ReservedActivityDuration.knownMinutes(0.0))
    }

    @Test
    fun negativeDurationIsUnknown() {
        assertNull(ReservedActivityDuration.knownMinutes(-1.0))
    }

    @Test
    fun positiveDurationIsTruncatedToWholeMinutes() {
        assertEquals(90, ReservedActivityDuration.knownMinutes(90.9))
    }
}
