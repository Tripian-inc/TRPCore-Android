package com.tripian.trpcore.ui.splash

import com.tripian.trpcore.base.ApiErrorMapper
import kotlinx.coroutines.CancellationException

/** The outcome of mapping a reservation's zone (booking destination id) to a Tripian city. */
internal sealed class ZoneCityLookup {

    data class Resolved(val cityId: Int) : ZoneCityLookup()

    /** A definitive answer without a city: no zone, no mapping, or a non-transient error. */
    object NoMatch : ZoneCityLookup()

    /** Offline, timeout, 5xx, 408 or 429: the zone's city is unknown this open. */
    object TransientFailure : ZoneCityLookup()

    companion object {

        private const val MAX_CAUSE_DEPTH = 8

        /**
         * Classifies a mapping [result]; a null or 0 city id is [NoMatch]. A [CancellationException]
         * anywhere in the failure's cause chain is rethrown.
         */
        fun of(result: Result<Int?>): ZoneCityLookup {
            val error = result.exceptionOrNull()
                ?: return result.getOrNull()?.takeIf { it != 0 }?.let { Resolved(it) } ?: NoMatch
            generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }
                .take(MAX_CAUSE_DEPTH)
                .firstOrNull { it is CancellationException }
                ?.let { throw it }
            return if (ApiErrorMapper.isTransientFailure(error)) TransientFailure else NoMatch
        }
    }
}
