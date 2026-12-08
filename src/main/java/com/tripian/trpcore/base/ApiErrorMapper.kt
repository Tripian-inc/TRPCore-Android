package com.tripian.trpcore.base

import com.google.gson.Gson
import com.tripian.one.util.BaseResponse
import com.tripian.trpcore.repository.MiscRepository
import com.tripian.trpcore.repository.TripianUserRepository
import com.tripian.trpcore.repository.base.ErrorModel
import com.tripian.trpcore.util.LanguageConst
import retrofit2.HttpException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/**
 * Translates any Throwable thrown from the repository / service layer into
 * the domain [ErrorModel] expected by ViewModels — single funnel shared by
 * every [SuspendUseCase].
 *
 * Non-HTTP, non-network failures carry the common error text; the raw exception
 * stays only as the cause. Side-effect: a refresh-token failure logs the user out.
 * The host is expected to re-call init/start through the SDK entry points.
 */
internal object ApiErrorMapper {

    private val gson by lazy { Gson() }

    fun map(
        throwable: Throwable,
        miscRepository: MiscRepository,
        tripianUserRepository: TripianUserRepository
    ): ErrorModel {
        return when (throwable) {
            is ErrorModel -> throwable

            is SocketException,
            is UnknownHostException,
            is InterruptedIOException,
            is SSLHandshakeException -> ErrorModel(
                miscRepository.getLanguageValueForKey(LanguageConst.NO_NETWORK)
            ).apply { initCause(throwable) }

            is HttpException -> mapHttpException(throwable, miscRepository, tripianUserRepository)

            else -> ErrorModel(
                miscRepository.getLanguageValueForKey(LanguageConst.COMMON_ERROR)
            ).apply { initCause(throwable) }
        }
    }

    private fun mapHttpException(
        e: HttpException,
        miscRepository: MiscRepository,
        tripianUserRepository: TripianUserRepository
    ): ErrorModel {
        val isRefreshTokenFailure = e.response()?.raw()?.request?.url
            ?.toString()
            ?.contains("refresh-token") == true

        if (isRefreshTokenFailure) {
            tripianUserRepository.logout()
            return ErrorModel(miscRepository.getLanguageValueForKey(LanguageConst.COMMON_ERROR))
        }

        return ErrorModel(
            serverMessage(e) ?: miscRepository.getLanguageValueForKey(LanguageConst.COMMON_ERROR)
        ).apply { initCause(e) }
    }

    /**
     * Language key for a user-facing failure alert that must never show raw backend
     * or exception text: [LanguageConst.NO_NETWORK] for connectivity failures,
     * [LanguageConst.COMMON_ERROR] for everything else.
     */
    fun userMessageKey(throwable: Throwable): String =
        if (isNetworkError(throwable)) LanguageConst.NO_NETWORK else LanguageConst.COMMON_ERROR

    /** True when [throwable] or any of its causes is a connectivity failure. */
    fun isNetworkError(throwable: Throwable): Boolean =
        generateSequence(throwable) { it.cause?.takeIf { cause -> cause !== it } }
            .take(MAX_CAUSE_DEPTH)
            .any {
                it is SocketException || it is InterruptedIOException ||
                    it is SSLHandshakeException || it is UnknownHostException
            }

    /**
     * True when [throwable] is worth retrying on a later open: a connectivity failure,
     * a timeout, or a 5xx / 408 / 429 response anywhere in its cause chain. Any other 4xx
     * is a definitive answer and not transient.
     */
    fun isTransientFailure(throwable: Throwable): Boolean =
        isNetworkError(throwable) ||
            generateSequence(throwable) { it.cause?.takeIf { cause -> cause !== it } }
                .take(MAX_CAUSE_DEPTH)
                .any { it is HttpException && isTransientHttpCode(it.code()) }

    private fun isTransientHttpCode(code: Int): Boolean =
        code in SERVER_ERROR_CODES || code in TRANSIENT_CLIENT_ERROR_CODES

    private const val MAX_CAUSE_DEPTH = 8
    private val SERVER_ERROR_CODES = 500..599
    private val TRANSIENT_CLIENT_ERROR_CODES = setOf(408, 429)

    /**
     * The `message` the API put in an error body — the only text that says *why*
     * a call was rejected. Null when the throwable carries no parsable body.
     */
    fun serverMessage(throwable: Throwable): String? {
        (throwable as? ErrorModel)?.errorDesc?.takeIf { it.isNotEmpty() }?.let { return it }
        val http = throwable as? HttpException ?: return null
        return runCatching {
            gson.fromJson(http.response()?.errorBody()?.string(), BaseResponse::class.java)?.message
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
