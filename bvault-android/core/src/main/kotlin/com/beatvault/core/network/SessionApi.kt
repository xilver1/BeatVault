package com.beatvault.core.network

import com.beatvault.core.session.SessionManager

/** Calls the server of the current session, on behalf of its user. */
class SessionApi(
    private val apis: ApiProvider,
    private val sessions: SessionManager,
) {
    /**
     * Fails with [AppError.Unauthorized] without a session, and also when the
     * session changed while the call was in flight: the answer then belongs to
     * an account that is gone and must not reach the cache.
     */
    suspend fun <T> call(block: suspend BeatVaultApi.() -> T): Outcome<T> {
        val session = sessions.load()
        if (session?.token == null) return Outcome.Failure(AppError.Unauthorized)
        val result = apiCall { apis.api(session.serverUrl).block() }
        return if (sessions.currentToken() == session.token) result else Outcome.Failure(AppError.Unauthorized)
    }
}
