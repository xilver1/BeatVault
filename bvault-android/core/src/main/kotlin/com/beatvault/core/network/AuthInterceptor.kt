package com.beatvault.core.network

import com.beatvault.core.session.SessionManager
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds `Authorization: Bearer <token>` to every request except login/register,
 * and reports a 401 on an authenticated request so the session is dropped and
 * the UI returns to the login screen (design §5.4).
 */
class AuthInterceptor(private val sessions: SessionManager) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val token = sessions.currentToken()
        if (token == null || path.endsWith("/auth/login") || path.endsWith("/auth/register")) {
            return chain.proceed(request)
        }
        val response = chain.proceed(
            request.newBuilder().header("Authorization", "Bearer $token").build(),
        )
        if (response.code == 401) sessions.onUnauthorized(token)
        return response
    }
}
