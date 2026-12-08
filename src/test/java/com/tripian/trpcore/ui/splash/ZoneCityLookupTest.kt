package com.tripian.trpcore.ui.splash

import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Pins down how a zone-to-city mapping result is classified. */
class ZoneCityLookupTest {

    private fun http(code: Int) = HttpException(
        Response.error<Any>(code, "{\"message\":\"m\"}".toResponseBody("application/json".toMediaType()))
    )

    private fun failure(error: Throwable) = ZoneCityLookup.of(Result.failure(error))

    @Test
    fun testNonZeroCityIsResolved() {
        assertEquals(ZoneCityLookup.Resolved(7), ZoneCityLookup.of(Result.success(7)))
    }

    @Test
    fun testNullCityIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, ZoneCityLookup.of(Result.success(null)))
    }

    @Test
    fun testZeroCityIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, ZoneCityLookup.of(Result.success(0)))
    }

    @Test
    fun testSocketTimeoutIsTransient() {
        assertEquals(ZoneCityLookup.TransientFailure, failure(SocketTimeoutException()))
    }

    @Test
    fun testUnknownHostIsTransient() {
        assertEquals(ZoneCityLookup.TransientFailure, failure(UnknownHostException()))
    }

    @Test
    fun testServerErrorIsTransient() {
        assertEquals(ZoneCityLookup.TransientFailure, failure(http(500)))
        assertEquals(ZoneCityLookup.TransientFailure, failure(http(503)))
    }

    @Test
    fun testRequestTimeoutAndTooManyRequestsAreTransient() {
        assertEquals(ZoneCityLookup.TransientFailure, failure(http(408)))
        assertEquals(ZoneCityLookup.TransientFailure, failure(http(429)))
    }

    @Test
    fun testBadRequestIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, failure(http(400)))
    }

    @Test
    fun testNotFoundIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, failure(http(404)))
    }

    @Test
    fun testParseErrorIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, failure(RuntimeException("malformed json")))
    }

    @Test
    fun testIllegalStateIsNoMatch() {
        assertEquals(ZoneCityLookup.NoMatch, failure(IllegalStateException("bad")))
    }

    @Test
    fun testCancellationIsRethrown() {
        val cancellation = CancellationException("cancelled")
        try {
            failure(cancellation)
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun testCancellationInCauseChainIsRethrown() {
        val cancellation = CancellationException("cancelled")
        val wrapped = RuntimeException("outer", IllegalStateException("middle", cancellation))
        try {
            failure(wrapped)
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun testCancellationWrappingTransientErrorIsStillRethrown() {
        val cancellation = CancellationException("cancelled").apply { initCause(SocketTimeoutException()) }
        try {
            failure(cancellation)
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }
}
