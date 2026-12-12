package com.beatvault.core.auth

import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.Outcome
import com.beatvault.core.server.ServerUrl
import com.beatvault.core.session.SessionManager
import com.beatvault.core.testScope
import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.session.StoredSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/** Milestone M2: login, error mapping and session handling against a fake server. */
class AuthRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val serverUrl = ServerUrl.fromTrusted("https://beatvault.test")
    private lateinit var sessions: SessionManager
    private lateinit var auth: AuthRepository
    private lateinit var apis: ApiProvider
    private var cacheClears = 0

    private val token = "ab".repeat(32)
    private val sessionJson =
        """{"token":"$token","user_id":"3c0e9a4e-1b7f-4a63-9c39-6a2b1f2d7e10","expires_at":"2027-01-10T18:30:00Z"}"""

    @Before
    fun setUp() {
        server.start()
        sessions = SessionManager(InMemoryDataStore<StoredSession?>(null), testScope())
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(sessions))
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        apis = ApiProvider(client, ApiProvider.defaultJson) { server.url("/") }
        auth = AuthRepository(apis, sessions, deviceName = "Test Phone", cache = { cacheClears++ })
    }

    @After
    fun tearDown() = server.close()

    private fun respond(code: Int, body: String = "") =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun loginSuccessStoresSessionAndSendsDeviceName() = runBlocking {
        respond(200, sessionJson)

        val result = auth.login(serverUrl, "  dj  ", "secret123")

        assertTrue(result is Outcome.Success)
        val saved = sessions.session.value!!
        assertEquals(token, saved.token)
        assertEquals("dj", saved.username)
        assertEquals("https://beatvault.test", saved.server)

        val request = server.takeRequest()
        assertEquals("/auth/login", request.url.encodedPath)
        assertNull("login must not carry a bearer token", request.headers["Authorization"])
        val body = request.body!!.utf8()
        assertTrue(body, "\"device_name\":\"Test Phone\"" in body)
        assertTrue(body, "\"username\":\"dj\"" in body)
    }

    @Test
    fun wrongCredentialsAreUnauthorizedAndNothingIsSaved() = runBlocking {
        respond(401, """{"error":"unauthorized"}""")
        assertEquals(Outcome.Failure(AppError.Unauthorized), auth.login(serverUrl, "dj", "nope"))
        assertNull(sessions.session.value?.token)
    }

    @Test
    fun serverErrorCarriesMessage() = runBlocking {
        respond(500, """{"error":"internal error"}""")
        assertEquals(Outcome.Failure(AppError.Server(500, "internal error")), auth.login(serverUrl, "dj", "x"))
    }

    @Test
    fun malformedSuccessIsProtocolError() = runBlocking {
        respond(200, """{"token":"x"}""")
        assertEquals(Outcome.Failure(AppError.Protocol), auth.login(serverUrl, "dj", "x"))
    }

    @Test
    fun unreachableServerIsNetworkError() = runBlocking {
        server.close()
        assertEquals(Outcome.Failure(AppError.Network), auth.checkServer(serverUrl))
    }

    @Test
    fun healthAcceptsPlainTextOk() = runBlocking {
        respond(200, "ok")
        assertEquals(Outcome.Success(Unit), auth.checkServer(serverUrl))
    }

    @Test
    fun authenticatedCallsCarryBearerToken() = runBlocking {
        respond(200, sessionJson)
        auth.login(serverUrl, "dj", "secret123")
        server.takeRequest()

        respond(200, "ok")
        auth.checkServer(serverUrl)
        assertEquals("Bearer $token", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun unauthorizedOnAnotherCallDropsTheSession() = runBlocking {
        respond(200, sessionJson)
        auth.login(serverUrl, "dj", "secret123")

        val expiry = async(start = CoroutineStart.UNDISPATCHED) { sessions.expired.first() }
        respond(401, """{"error":"unauthorized"}""")
        assertEquals(Outcome.Failure(AppError.Unauthorized), auth.checkServer(serverUrl))

        withTimeout(2_000) { expiry.await() } // an expiry event is emitted …
        val after = sessions.session.value!!
        assertNull(after.token) // … the token is gone …
        assertEquals("dj", after.username) // … and server + username are kept for re-login.
        assertEquals("https://beatvault.test", after.server)
    }

    @Test
    fun logoutRevokesServerSideAndForgetsToken() = runBlocking {
        respond(200, sessionJson)
        auth.login(serverUrl, "dj", "secret123")
        server.takeRequest()

        respond(204)
        auth.logout()

        val request = server.takeRequest()
        assertEquals("/auth/logout", request.url.encodedPath)
        assertEquals("Bearer $token", request.headers["Authorization"])
        assertNull(sessions.session.value?.token)
    }

    @Test
    fun logoutStillForgetsTokenWhenServerIsDown() = runBlocking {
        respond(200, sessionJson)
        auth.login(serverUrl, "dj", "secret123")
        server.close()

        auth.logout()
        assertNull(sessions.session.value?.token)
    }

    @Test
    fun cachedDataNeverOutlivesTheAccount() = runBlocking {
        respond(401)
        auth.login(serverUrl, "dj", "wrong-pass")
        assertEquals("a failed login changes nothing", 0, cacheClears)

        respond(200, sessionJson)
        auth.login(serverUrl, "dj", "secret123")
        assertEquals(1, cacheClears)

        respond(204)
        auth.logout()
        assertEquals(2, cacheClears)
    }
}
