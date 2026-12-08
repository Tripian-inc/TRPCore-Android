package com.tripian.trpcore.base

import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.TripianUserRepository
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.util.LanguageConst
import io.mockk.every
import io.mockk.mockk
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/** Pins which user-facing message key each failure type maps to. */
class ApiErrorMapperUserMessageKeyTest {

    private val misc: MiscRepository = mockk(relaxed = true) {
        every { getLanguageValueForKey(LanguageConst.NO_NETWORK) } returns "NO_NETWORK_TEXT"
        every { getLanguageValueForKey(LanguageConst.COMMON_ERROR) } returns "COMMON_ERROR_TEXT"
    }
    private val user: TripianUserRepository = mockk(relaxed = true)

    private fun httpException(): HttpException {
        val body = "{\"message\":\"raw server text\"}".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(500, body))
    }

    private val networkErrors: List<Throwable>
        get() = listOf(
            ConnectException("c"),
            SocketTimeoutException("s"),
            SSLHandshakeException("ssl"),
            UnknownHostException("host")
        )

    @Test
    fun rawNetworkExceptionsMapToNoNetwork() {
        networkErrors.forEach {
            assertTrue(ApiErrorMapper.isNetworkError(it))
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(it))
        }
    }

    @Test
    fun wrappedNetworkExceptionsMapToNoNetwork() {
        networkErrors.forEach {
            val wrapped = RuntimeException("outer", IllegalStateException("mid", it))
            assertTrue(ApiErrorMapper.isNetworkError(wrapped))
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(wrapped))
        }
    }

    @Test
    fun genericExceptionMapsToCommonError() {
        val e = RuntimeException("boom")
        assertFalse(ApiErrorMapper.isNetworkError(e))
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(e))
    }

    @Test
    fun httpExceptionWithBodyMessageMapsToCommonError() {
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(httpException()))
    }

    @Test
    fun plainErrorModelWithServerTextMapsToCommonError() {
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(ErrorModel("raw server text")))
    }

    @Test
    fun mappedConnectExceptionKeepsNoNetworkTextAndKey() {
        val mapped = ApiErrorMapper.map(ConnectException(), misc, user)
        assertEquals("NO_NETWORK_TEXT", mapped.errorDesc)
        assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(mapped))
    }

    @Test
    fun mappedTimeoutAndSslKeepNoNetworkKey() {
        listOf(SocketTimeoutException("t"), SSLHandshakeException("s")).forEach {
            val mapped = ApiErrorMapper.map(it, misc, user)
            assertEquals("NO_NETWORK_TEXT", mapped.errorDesc)
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(mapped))
        }
    }

    @Test
    fun mappedUnknownHostMapsToNoNetworkKey() {
        val mapped = ApiErrorMapper.map(UnknownHostException("x"), misc, user)
        assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(mapped))
    }

    @Test
    fun mappedUnknownHostUsesNoNetworkTextInsteadOfTheRawMessage() {
        val cause = UnknownHostException("Unable to resolve host \"api.example.com\"")
        val mapped = ApiErrorMapper.map(cause, misc, user)
        assertEquals("NO_NETWORK_TEXT", mapped.errorDesc)
        assertEquals(cause, mapped.cause)
    }

    @Test
    fun mappedHttpExceptionMapsToCommonError() {
        val mapped = ApiErrorMapper.map(httpException(), misc, user)
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(mapped))
    }

    @Test
    fun mappedGenericExceptionMapsToCommonErrorAndKeepsCause() {
        val cause = RuntimeException("boom")
        val mapped = ApiErrorMapper.map(cause, misc, user)
        assertEquals(cause, mapped.cause)
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(mapped))
    }

    private val broaderNetworkErrors: List<Throwable>
        get() = listOf(
            SocketException("Connection reset"),
            NoRouteToHostException("no route"),
            InterruptedIOException("timeout")
        )

    @Test
    fun rawSocketAndInterruptedIoExceptionsMapToNoNetwork() {
        broaderNetworkErrors.forEach {
            assertTrue(ApiErrorMapper.isNetworkError(it))
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(it))
        }
    }

    @Test
    fun wrappedSocketAndInterruptedIoExceptionsMapToNoNetwork() {
        broaderNetworkErrors.forEach {
            val wrapped = RuntimeException("outer", IllegalStateException("mid", it))
            assertTrue(ApiErrorMapper.isNetworkError(wrapped))
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(wrapped))
        }
    }

    @Test
    fun plainIoExceptionMapsToCommonError() {
        val e = IOException("disk")
        assertFalse(ApiErrorMapper.isNetworkError(e))
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(e))
    }

    @Test
    fun mappedSocketAndInterruptedIoExceptionsUseNoNetworkTextAndKeepCause() {
        broaderNetworkErrors.forEach {
            val mapped = ApiErrorMapper.map(it, misc, user)
            assertEquals("NO_NETWORK_TEXT", mapped.errorDesc)
            assertEquals(it, mapped.cause)
            assertEquals(LanguageConst.NO_NETWORK, ApiErrorMapper.userMessageKey(mapped))
        }
    }

    @Test
    fun mappedPlainIoExceptionIsNotTreatedAsNoNetwork() {
        val mapped = ApiErrorMapper.map(IOException("disk"), misc, user)
        assertEquals("COMMON_ERROR_TEXT", mapped.errorDesc)
        assertEquals(LanguageConst.COMMON_ERROR, ApiErrorMapper.userMessageKey(mapped))
    }

    @Test
    fun mappedGenericExceptionsNeverExposeTheRawMessage() {
        listOf(
            RuntimeException("Step data is null"),
            com.google.gson.stream.MalformedJsonException("Step data is null"),
            java.io.EOFException("Step data is null")
        ).forEach {
            val mapped = ApiErrorMapper.map(it, misc, user)
            assertEquals("COMMON_ERROR_TEXT", mapped.errorDesc)
            assertEquals(it, mapped.cause)
            assertFalse(mapped.errorDesc.orEmpty().contains("Step data is null"))
        }
    }
}
