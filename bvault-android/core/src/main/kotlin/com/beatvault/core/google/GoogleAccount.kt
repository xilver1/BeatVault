package com.beatvault.core.google

import androidx.datastore.core.DataStore
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The user's permission to read their YouTube account, given on Google's own page. */
interface GoogleAccount {
    suspend fun isConnected(): Boolean

    /**
     * Asks for the permission: [open] gets the page to show in a browser, and
     * [comeBack] is called once the user has answered there. It must return with the
     * app in front: Android leaves the ones behind another without network, and Google
     * has yet to be asked for what the answer is worth. Cancelling it gives up.
     */
    suspend fun connect(open: (String) -> Unit, comeBack: suspend () -> Unit): Outcome<Unit>

    /** Takes the permission back, also at Google if it can be reached. */
    suspend fun disconnect()
}

/** How Google knows BeatVault: the same registration as the CLI's. */
data class GoogleClient(val id: String, val secret: String)

/** What is kept between uses. It stays on this phone, encrypted. */
@Serializable
data class GoogleGrant(val refreshToken: String)

class BrowserGoogleAccount(
    /** Null in builds made without it. */
    private val client: GoogleClient?,
    private val grant: DataStore<GoogleGrant?>,
    http: OkHttpClient,
    private val endpoints: GoogleEndpoints = GoogleEndpoints(),
    /** What the browser shows once it is done. */
    private val doneText: String = "",
    private val clock: Clock = Clock.systemUTC(),
    private val patience: Duration = 10.minutes,
    private val retryDelay: Duration = 1.seconds,
) : GoogleAccount {
    private class Access(val token: String, val until: Long)

    private val oauth: GoogleOAuthApi = googleApi(endpoints.oauth, http)
    private val refreshing = Mutex()

    @Volatile private var access: Access? = null

    override suspend fun isConnected() = client != null && grant.data.first() != null

    override suspend fun connect(open: (String) -> Unit, comeBack: suspend () -> Unit): Outcome<Unit> {
        if (client == null) return Outcome.Failure(AppError.GoogleUnavailable)
        val state = secret()
        val verifier = secret()
        val receiver = LoopbackReceiver.open(doneText)
        val redirect = receiver.redirectUri
        val answer = receiver.use {
            open(consentUrl(client, redirect, state, verifier).toString())
            withTimeoutOrNull(patience) { it.await { url -> url.queryParameter("state") == state } }
        }
        comeBack()
        val code = answer?.queryParameter("code") ?: return Outcome.Failure(AppError.GoogleDenied)
        return when (val token = persistently { oauth.exchange(client.id, client.secret, code, verifier, redirect) }) {
            is Outcome.Failure -> token
            is Outcome.Success -> {
                // The page lets the user untick it.
                if (SCOPE !in token.value.scope.split(' ')) return Outcome.Failure(AppError.GoogleDenied)
                val refreshToken = token.value.refreshToken ?: return Outcome.Failure(AppError.Google(200, "no refresh_token"))
                grant.updateData { GoogleGrant(refreshToken) }
                remember(token.value)
                Outcome.Success(Unit)
            }
        }
    }

    /** The network may take a moment to be back after the app is. */
    private suspend fun <T> persistently(call: suspend () -> T): Outcome<T> {
        repeat(ATTEMPTS - 1) {
            val result = googleCall(call)
            if (result !is Outcome.Failure || result.error !is AppError.GoogleUnreachable) return result
            delay(retryDelay)
        }
        return googleCall(call)
    }

    private fun consentUrl(client: GoogleClient, redirect: String, state: String, verifier: String): HttpUrl =
        endpoints.consent.newBuilder()
            .addQueryParameter("client_id", client.id)
            .addQueryParameter("redirect_uri", redirect)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", SCOPE)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", sha256(verifier))
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("prompt", "consent select_account")
            .build()

    override suspend fun disconnect() {
        val token = grant.data.first()?.refreshToken ?: return
        googleCall { oauth.revoke(token) }
        forget()
    }

    /** Another BeatVault user must not find this one's account here. */
    suspend fun forget() {
        access = null
        grant.updateData { null }
    }

    /**
     * Runs [call] with a token that works, or fails with [AppError.YouTubeSignIn]
     * if there is no permission: never given, taken back, or run out.
     */
    internal suspend fun <T> withToken(call: suspend (authorization: String) -> T): Outcome<T> {
        repeat(2) {
            val token = when (val token = token()) {
                is Outcome.Failure -> return token
                is Outcome.Success -> token.value
            }
            val result = googleCall { call("Bearer $token") }
            if (((result as? Outcome.Failure)?.error as? AppError.Google)?.code != 401) return result
            // Taken back before its time: a new one says whether for good.
            access = null
        }
        return Outcome.Failure(AppError.YouTubeSignIn)
    }

    private suspend fun token(): Outcome<String> = refreshing.withLock {
        val kept = grant.data.first()
        if (client == null || kept == null) return Outcome.Failure(AppError.YouTubeSignIn)
        access?.takeIf { it.until > clock.millis() }?.let { return Outcome.Success(it.token) }
        when (val token = googleCall { oauth.refresh(client.id, client.secret, kept.refreshToken) }) {
            is Outcome.Success -> Outcome.Success(remember(token.value))
            is Outcome.Failure -> {
                if ((token.error as? AppError.Google)?.detail != "invalid_grant") return token
                forget()
                Outcome.Failure(AppError.YouTubeSignIn)
            }
        }
    }

    private fun remember(token: TokenDto): String {
        access = Access(token.accessToken, clock.millis() + (token.expiresIn - MARGIN_SECS) * 1000)
        return token.accessToken
    }

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        const val MARGIN_SECS = 60
        const val ATTEMPTS = 8
        const val SECRET_BYTES = 32

        val base64: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

        fun secret(): String = base64.encodeToString(ByteArray(SECRET_BYTES).also(SecureRandom()::nextBytes))

        fun sha256(text: String): String =
            base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()))
    }
}
