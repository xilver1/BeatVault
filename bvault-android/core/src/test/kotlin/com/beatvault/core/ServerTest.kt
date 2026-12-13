package com.beatvault.core

import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before

/** For tests of the app's half of a contract with the gateway: a server that answers what it is told. */
abstract class ServerTest {
    protected val server = MockWebServer()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    protected val api = SessionApi(
        ApiProvider(OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build(), ApiProvider.defaultJson) { server.url("/") },
        sessions,
    )

    @Before
    fun startServer() = server.start()

    @After
    fun stopServer() = server.close()

    protected fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    protected fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    /** Like `POST /tracks {"a":1}`. */
    protected fun nextRequest(): String = server.takeRequest().let { request ->
        listOfNotNull(request.method, request.url.encodedPath, request.body?.utf8()?.takeIf { it.isNotEmpty() }).joinToString(" ")
    }
}
