package com.tripian.trpcore.domain

import com.tripian.one.TokenManager
import com.tripian.one.api.users.model.LoginResponse
import com.tripian.trpcore.base.SuspendUseCase
import com.tripian.trpcore.util.Preferences
import com.tripian.trpcore.util.extensions.getDeviceId
import javax.inject.Inject

class DoLightLogin @Inject constructor(
    val pref: Preferences
) : SuspendUseCase<LoginResponse, DoLightLogin.Params>() {

    class Params(
        val firstName: String? = null,
        val lastName: String? = null,
        val uniqueId: String? = null,
    )

    /** The identity a light login with [uniqueId] signs in: the given id, or the device id when empty. */
    fun resolveUniqueId(uniqueId: String?): String =
        if (uniqueId.isNullOrEmpty()) getDeviceId(pref) else uniqueId

    /** The access token of the current session, or null when no one is signed in. */
    fun currentSessionToken(): String? = TokenManager.token?.idToken

    override suspend fun execute(params: Params): LoginResponse {
        val resolvedUniqueId = resolveUniqueId(params.uniqueId)
        val response = tripianUserRepository.lightLoginAsync(
            uniqueId = resolvedUniqueId,
            firstName = params.firstName,
            lastName = params.lastName
        )
        pref.setString(Preferences.Keys.ACTIVE_UNIQUE_ID, resolvedUniqueId)
        return response
    }
}
