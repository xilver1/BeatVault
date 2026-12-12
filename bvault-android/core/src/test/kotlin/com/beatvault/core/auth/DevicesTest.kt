package com.beatvault.core.auth

import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import com.beatvault.core.testScope
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** Milestone M3. */
class DevicesTest {
    private val server = MockWebServer()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    private lateinit var devices: Devices

    @Before
    fun setUp() {
        server.start()
        devices = ServerDevices(SessionApi(ApiProvider(OkHttpClient(), ApiProvider.defaultJson) { server.url("/") }, sessions))
    }

    @After
    fun tearDown() = server.close()

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun listsAndSignsOut() = runBlocking {
        answer(
            """[{"id":"1","device_name":"Google Pixel 8","created_at":"x","last_seen_at":"2026-12-12T10:00:00.5Z","expires_at":"x","current":true},
                {"id":"2","device_name":null,"last_seen_at":"2026-12-01T10:00:00Z","current":false}]""",
        )
        assertEquals(
            Outcome.Success(
                listOf(
                    Device("1", "Google Pixel 8", Instant.parse("2026-12-12T10:00:00.5Z"), current = true),
                    Device("2", null, Instant.parse("2026-12-01T10:00:00Z"), current = false),
                ),
            ),
            devices.list(),
        )
        server.takeRequest()
        answer("", 204)
        assertEquals(Outcome.Success(Unit), devices.signOut("2"))
        val request = server.takeRequest()
        assertEquals("DELETE /auth/sessions/2", "${request.method} ${request.url.encodedPath}")
        answer("""{"error":"not found"}""", 404)
        assertEquals(Outcome.Failure(AppError.NotFound), devices.signOut("2"))
    }
}
