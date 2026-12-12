package com.beatvault.core.auth

import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.CredentialsDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.apiCall
import com.beatvault.core.server.ServerUrl
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession

/** What the UI needs from authentication; faked in ViewModel tests. */
interface AuthService {
    suspend fun checkServer(server: ServerUrl): Outcome<Unit>
    suspend fun selectServer(server: ServerUrl)
    suspend fun login(server: ServerUrl, username: String, password: String): Outcome<StoredSession>
    suspend fun logout()
}

/** Whatever the app caches about the signed-in account; never shown to another one. */
fun interface AccountCache {
    suspend fun clear()
}

class AuthRepository(
    private val apis: ApiProvider,
    private val sessions: SessionManager,
    private val deviceName: String,
    private val cache: AccountCache,
) : AuthService {
    /** Connectivity probe for the welcome screen: any 2xx from `/health`. */
    override suspend fun checkServer(server: ServerUrl): Outcome<Unit> =
        apiCall { apis.api(server).health().close() }

    /** Remembers the chosen server even before logging in. */
    override suspend fun selectServer(server: ServerUrl) {
        val current = sessions.load()
        if (current?.server != server.value) sessions.save(StoredSession(server = server.value))
    }

    override suspend fun login(server: ServerUrl, username: String, password: String): Outcome<StoredSession> {
        val result = apiCall {
            apis.api(server).login(CredentialsDto(username.trim(), password, deviceName))
        }
        return when (result) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val session = StoredSession(
                    server = server.value,
                    username = username.trim(),
                    token = result.value.token,
                    userId = result.value.userId,
                    expiresAt = result.value.expiresAt,
                )
                // After an expired session the cache is still there, and whoever
                // logs in now may be someone else.
                cache.clear()
                sessions.save(session)
                Outcome.Success(session)
            }
        }
    }

    /** Revokes the token server-side (best effort), then forgets it and the cached data. */
    override suspend fun logout() {
        val current = sessions.load() ?: return
        if (current.isAuthenticated) apiCall { apis.api(current.serverUrl).logout() }
        sessions.save(current.loggedOut())
        cache.clear()
    }
}
