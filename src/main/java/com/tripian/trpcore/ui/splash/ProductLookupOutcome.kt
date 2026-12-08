package com.tripian.trpcore.ui.splash

import com.tripian.one.api.tour.model.TourProduct
import com.tripian.one.api.tour.model.TourProductLookupResponse
import com.tripian.trpcore.base.ApiErrorMapper
import kotlinx.coroutines.CancellationException

/**
 * The product lookup of one host reservation while the itinerary is built.
 *
 * @property product the looked-up product; null when there was nothing to look up, the
 *   response carried no product, or the call failed.
 * @property failed true only for a transient failure (offline, timeout, 5xx, 408, 429); a
 *   response without a product, without a city or without a duration, and any other 4xx,
 *   is a definitive answer.
 */
internal data class ProductLookupOutcome(val product: TourProduct?, val failed: Boolean) {

    companion object {

        val NOT_LOOKED_UP = ProductLookupOutcome(product = null, failed = false)

        private const val MAX_CAUSE_DEPTH = 8

        /**
         * Classifies a lookup [result]. A [CancellationException], thrown directly by a cancelled
         * caller or wrapped as the cause of the use case's error model, is rethrown.
         */
        fun of(result: Result<TourProductLookupResponse>): ProductLookupOutcome {
            val error = result.exceptionOrNull()
                ?: return ProductLookupOutcome(result.getOrNull()?.data, failed = false)
            generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }
                .take(MAX_CAUSE_DEPTH)
                .firstOrNull { it is CancellationException }
                ?.let { throw it }
            return ProductLookupOutcome(product = null, failed = ApiErrorMapper.isTransientFailure(error))
        }
    }
}
