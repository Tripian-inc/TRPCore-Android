package com.tripian.trpcore.ui.splash

import com.tripian.one.api.tour.model.TourProduct
import com.tripian.one.api.tour.model.TourProductLookupResponse
import com.tripian.trpcore.base.ApiErrorMapper
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.repository.TripianUserRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Only a transient failure flags a lookup; an empty or city-less success does not. */
class ProductLookupOutcomeTest {

    private val misc: MiscRepository = mockk(relaxed = true) {
        every { getLanguageValueForKey(any()) } returns "text"
    }
    private val user: TripianUserRepository = mockk(relaxed = true)

    private fun http(code: Int) = HttpException(
        Response.error<Any>(code, "{\"message\":\"m\"}".toResponseBody("application/json".toMediaType()))
    )

    private fun response(product: TourProduct?) = mockk<TourProductLookupResponse> {
        every { data } returns product
    }

    @Test
    fun successWithZeroCityKeepsProductAndIsNotFailed() {
        val product = TourProduct().apply { cityId = 0 }
        val outcome = ProductLookupOutcome.of(Result.success(response(product)))
        assertFalse(outcome.failed)
        assertEquals(product, outcome.product)
    }

    @Test
    fun successWithNullDataIsNotFailed() {
        val outcome = ProductLookupOutcome.of(Result.success(response(null)))
        assertFalse(outcome.failed)
        assertNull(outcome.product)
    }

    @Test
    fun networkAndServerErrorsAreFailed() {
        listOf(UnknownHostException("h"), SocketTimeoutException("t"), http(503)).forEach {
            val outcome = ProductLookupOutcome.of(Result.failure(it))
            assertTrue(it.toString(), outcome.failed)
            assertNull(outcome.product)
        }
    }

    @Test
    fun serverErrorWrappedAsErrorModelCauseIsFailed() {
        val mapped = ApiErrorMapper.map(http(503), misc, user)
        assertTrue(ProductLookupOutcome.of(Result.failure(mapped)).failed)
    }

    @Test
    fun clientErrorIsNotFailed() {
        assertFalse(ProductLookupOutcome.of(Result.failure(http(404))).failed)
        assertFalse(ProductLookupOutcome.of(Result.failure(ApiErrorMapper.map(http(404), misc, user))).failed)
    }

    @Test
    fun cancellationIsRethrown() {
        try {
            ProductLookupOutcome.of(Result.failure(CancellationException("c")))
            fail()
        } catch (expected: CancellationException) {
        }
    }

    @Test
    fun notLookedUpIsNotFailed() {
        assertFalse(ProductLookupOutcome.NOT_LOOKED_UP.failed)
        assertNull(ProductLookupOutcome.NOT_LOOKED_UP.product)
    }

    @Test
    fun isTransientFailureCoversNetworkServerAndClientErrors() {
        assertTrue(ApiErrorMapper.isTransientFailure(UnknownHostException("h")))
        assertTrue(ApiErrorMapper.isTransientFailure(SocketTimeoutException("t")))
        assertTrue(ApiErrorMapper.isTransientFailure(http(500)))
        assertTrue(ApiErrorMapper.isTransientFailure(http(599)))
        assertTrue(ApiErrorMapper.isTransientFailure(ApiErrorMapper.map(http(503), misc, user)))
        assertFalse(ApiErrorMapper.isTransientFailure(http(404)))
        assertFalse(ApiErrorMapper.isTransientFailure(http(400)))
        assertFalse(ApiErrorMapper.isTransientFailure(RuntimeException("x")))
    }

    @Test
    fun mappedHttpExceptionKeepsTheHttpExceptionAsCause() {
        val e = http(503)
        assertEquals(e, ApiErrorMapper.map(e, misc, user).cause)
    }

    private fun wrapped(cause: Throwable) = ErrorModel("m", 0).apply { initCause(cause) }

    @Test
    fun requestTimeoutAndTooManyRequestsAreFailed() {
        listOf(408, 429).forEach {
            assertTrue(it.toString(), ProductLookupOutcome.of(Result.failure(http(it))).failed)
            assertTrue(it.toString(), ApiErrorMapper.isTransientFailure(http(it)))
        }
    }

    @Test
    fun badRequestAndNotFoundAreNotTransient() {
        listOf(400, 401, 403, 404).forEach {
            assertFalse(it.toString(), ProductLookupOutcome.of(Result.failure(http(it))).failed)
            assertFalse(it.toString(), ApiErrorMapper.isTransientFailure(http(it)))
        }
    }

    @Test
    fun transientCodesWrappedAsErrorModelCauseAreFailed() {
        listOf(408, 429, 503).forEach {
            assertTrue(it.toString(), ProductLookupOutcome.of(Result.failure(wrapped(http(it)))).failed)
            assertTrue(it.toString(), ApiErrorMapper.isTransientFailure(wrapped(http(it))))
        }
    }

    @Test
    fun nonTransientCodesWrappedAsErrorModelCauseAreNotFailed() {
        listOf(400, 404).forEach {
            assertFalse(it.toString(), ProductLookupOutcome.of(Result.failure(wrapped(http(it)))).failed)
            assertFalse(it.toString(), ApiErrorMapper.isTransientFailure(wrapped(http(it))))
        }
    }

    @Test
    fun cancellationWrappedAsErrorModelCauseIsRethrown() {
        try {
            ProductLookupOutcome.of(Result.failure(wrapped(CancellationException("c"))))
            fail()
        } catch (expected: CancellationException) {
        }
    }
}
