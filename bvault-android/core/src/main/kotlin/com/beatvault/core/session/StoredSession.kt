package com.beatvault.core.session

import com.beatvault.core.server.ServerUrl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the app remembers between launches. The server and username survive a
 * logout; the token does not. The whole record is encrypted at rest.
 */
@Serializable
data class StoredSession(
    val server: String,
    val username: String? = null,
    val token: String? = null,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
) {
    val isAuthenticated: Boolean get() = token != null
    val serverUrl: ServerUrl get() = ServerUrl.fromTrusted(server)

    fun loggedOut(): StoredSession = copy(token = null, userId = null, expiresAt = null)
}
