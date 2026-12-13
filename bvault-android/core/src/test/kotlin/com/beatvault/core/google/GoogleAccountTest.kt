package com.beatvault.core.google

import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.YouTubePlaylist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ConnectException
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/** Asking Google for the user's playlists, the way the CLI does. */
class GoogleAccountTest {
    private val google = MockWebServer()
    private val grant = InMemoryDataStore<GoogleGrant?>(null)
    private val http = OkHttpClient()
    private var now = Instant.parse("2026-12-13T10:00:00Z")

    /** What Google is asked, and what it answers by path. */
    private val asked = mutableListOf<Pair<HttpUrl, Map<String, String>>>()
    private val answers = mutableMapOf<String, (RecordedRequest) -> MockResponse>()

    private val scope = "https://www.googleapis.com/auth/youtube.readonly"

    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()

    private fun form(request: RecordedRequest) = request.body?.utf8().orEmpty().split('&').filter { it.isNotEmpty() }
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    @Before
    fun setUp() {
        google.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(asked) { asked += request.url to form(request) }
                return answers[request.url.encodedPath]?.invoke(request) ?: json("""{"error":{"code":404}}""", 404)
            }
        }
        google.start()
        answers["/token"] = { json("""{"access_token":"a1","expires_in":3600,"refresh_token":"r1","scope":"$scope","token_type":"Bearer"}""") }
        answers["/revoke"] = { json("{}") }
    }

    @After
    fun tearDown() = google.close()

    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }
    private val endpoints get() = GoogleEndpoints(google.url("/consent"), google.url("/"), google.url("/"))
    private fun account(client: GoogleClient? = GoogleClient("id", "s"), patience: kotlin.time.Duration = 1.minutes) =
        BrowserGoogleAccount(client, grant, http, endpoints, "Vuelve", clock, patience, retryDelay = 1.milliseconds)

    private fun visit(url: HttpUrl): Pair<Int, String> =
        http.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body.string() }

    /** A browser in which the user answers [answer] on Google's page. */
    private suspend fun BrowserGoogleAccount.connectAnswering(comeBack: suspend () -> Unit = {}, answer: (HttpUrl, HttpUrl.Builder) -> Unit): Outcome<Unit> {
        val browser = CompletableDeferred<Pair<Int, String>>()
        val result = withTimeout(20_000) {
            connect(comeBack = comeBack, open = { page ->
                Thread {
                    val url = page.toHttpUrl()
                    val back = url.queryParameter("redirect_uri")!!.toHttpUrl().newBuilder().addQueryParameter("state", url.queryParameter("state"))
                    answer(url, back)
                    browser.complete(visit(back.build()))
                }.start()
            })
        }
        val (code, text) = browser.await()
        assertEquals(200, code)
        assertTrue(text, "Vuelve" in text)
        return result
    }

    @Test
    fun givingPermissionOnGooglesPageConnects() = runBlocking {
        val account = account()
        assertFalse(account.isConnected())
        lateinit var page: HttpUrl
        val result = account.connectAnswering { url, back ->
            page = url
            back.addQueryParameter("code", "c/1")
        }
        assertEquals(Outcome.Success(Unit), result)
        assertTrue(account.isConnected())
        assertEquals(GoogleGrant("r1"), grant.data.first())

        assertEquals("only to read", scope, page.queryParameter("scope"))
        assertEquals("127.0.0.1", page.queryParameter("redirect_uri")!!.toHttpUrl().host)
        val (_, sent) = asked.single()
        assertEquals(listOf("id", "s", "c/1", "authorization_code"), listOf("client_id", "client_secret", "code", "grant_type").map(sent::get))
        assertEquals(page.queryParameter("redirect_uri"), sent["redirect_uri"])
        val hash = MessageDigest.getInstance("SHA-256").digest(sent.getValue("code_verifier").encodeToByteArray())
        assertEquals(page.queryParameter("code_challenge"), Base64.getUrlEncoder().withoutPadding().encodeToString(hash))
    }

    @Test
    fun sayingNoIsNotAFailureOfTheApp() = runBlocking {
        val account = account()
        assertEquals(
            Outcome.Failure(AppError.GoogleDenied),
            account.connectAnswering { _, back -> back.addQueryParameter("error", "access_denied") },
        )
        assertTrue("nothing to exchange", asked.isEmpty())

        answers["/token"] = { json("""{"access_token":"a","expires_in":3600,"refresh_token":"r","scope":"openid"}""") }
        assertEquals(Outcome.Failure(AppError.GoogleDenied), account.connectAnswering { _, back -> back.addQueryParameter("code", "c") })
        assertFalse("without the playlists it is no use", account.isConnected())

    }

    /**
     * While the browser is in front, Android lets this app have no network. Asking
     * Google at that moment failed on a real phone, and was blamed on the server.
     */
    @Test
    fun googleIsOnlyAskedOnceTheAppIsBack() = runBlocking {
        var inFront = false
        var failures = 3 // the network takes a little longer than the app to be back
        answers["/token"] = {
            assertTrue("asked from behind the browser", inFront)
            if (failures-- > 0) MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
            else json("""{"access_token":"a1","expires_in":3600,"refresh_token":"r1","scope":"$scope"}""")
        }
        val account = account()
        assertEquals(Outcome.Success(Unit), account.connectAnswering(comeBack = { inFront = true }) { _, back -> back.addQueryParameter("code", "c") })
        assertTrue(account.isConnected())
    }

    @Test
    fun failuresOfGoogleAreToldAsSuch() = runBlocking {
        suspend fun connect() = account().connectAnswering { _, back -> back.addQueryParameter("code", "c") }
        answers["/token"] = { json("""{"error":"invalid_client","error_description":"Unauthorized"}""", 401) }
        assertEquals(Outcome.Failure(AppError.Google(401, "invalid_client")), connect())
        answers["/token"] = { json("<html>", 502) }
        assertEquals(Outcome.Failure(AppError.Google(502, "")), connect())
        answers["/token"] = { json("""{"hello":1}""") }
        assertEquals(Outcome.Failure(AppError.Google(200, "MissingFieldException")), connect())

        val off = google.url("/")
        connected()
        answers["/token"] = { json("""{"access_token":"a1","expires_in":3600}""") }
        answers["/youtube/v3/playlists"] = { json("""{"error":{"code":403,"message":"YouTube Data API v3 is disabled"}}""", 403) }
        assertEquals(Outcome.Failure(AppError.Google(403, "YouTube Data API v3 is disabled")), GoogleYouTube(account(), http, endpoints).myPlaylists())

        google.close()
        val nobody = GoogleEndpoints(off, off, off)
        val alone = BrowserGoogleAccount(GoogleClient("id", "s"), grant, http, nobody, clock = clock)
        val failure = GoogleYouTube(alone, http, nobody).myPlaylists() as Outcome.Failure
        assertEquals(AppError.GoogleUnreachable("ConnectException"), failure.error)
    }

    @Test
    fun onlyTheAnswerToThisQuestionCounts() = runBlocking {
        val result = account().connectAnswering { _, back ->
            val real = back.build()
            // A connection opened ahead of time, the icon, and another app trying its luck.
            Socket("127.0.0.1", real.port)
            assertEquals(404, visit(real.newBuilder().query(null).encodedPath("/favicon.ico").build()).first)
            assertEquals(404, visit(real.newBuilder().query(null).addQueryParameter("state", "guess").addQueryParameter("code", "evil").build()).first)
            back.addQueryParameter("code", "good")
        }
        assertEquals(Outcome.Success(Unit), result)
        assertEquals("good", asked.single().second["code"])
    }

    @Test
    fun givingUpClosesTheDoor() = runBlocking {
        val opened = CompletableDeferred<HttpUrl>()
        val connecting = async(Dispatchers.Default) { account().connect({ opened.complete(it.toHttpUrl()) }, {}) }
        val port = opened.await().queryParameter("redirect_uri")!!.toHttpUrl().port
        withTimeout(3_000) { connecting.cancelAndJoin() }
        assertTrue(runCatching { Socket("127.0.0.1", port).close() }.exceptionOrNull() is ConnectException)

        assertEquals("nobody came back", Outcome.Failure(AppError.GoogleDenied), account(patience = 50.milliseconds).connect({}, {}))
        assertEquals(Outcome.Failure(AppError.GoogleUnavailable), account(client = null).connect({ error("nothing to open") }, {}))
    }

    private fun playlists(vararg items: String, next: String? = null) =
        json("""{"items":[${items.joinToString(",")}]${next?.let { ""","nextPageToken":"$it"""" }.orEmpty()}}""")

    private fun playlist(id: String, title: String, count: Int) =
        """{"id":"$id","snippet":{"title":"$title","channelTitle":"Yo"},"contentDetails":{"itemCount":$count}}"""

    private fun connected() = runBlocking { grant.updateData { GoogleGrant("r0") } }

    @Test
    fun allMyPlaylistsWithTheSavedPermission() = runBlocking {
        connected()
        answers["/youtube/v3/playlists"] = { request ->
            assertEquals("Bearer a1", request.headers["Authorization"])
            assertEquals("true", request.url.queryParameter("mine"))
            if (request.url.queryParameter("pageToken") == null) playlists(playlist("PL1", "Techno", 48), next = "p2") else playlists(playlist("PL2", "Privada", 3))
        }
        val youTube = GoogleYouTube(account(), http, endpoints)
        val expected = listOf(
            YouTubePlaylist("Techno", "https://www.youtube.com/playlist?list=PL1", 48),
            YouTubePlaylist("Privada", "https://www.youtube.com/playlist?list=PL2", 3),
        )
        assertEquals(Outcome.Success(expected), youTube.myPlaylists())
        assertEquals("r0", asked.first().second["refresh_token"])

        youTube.myPlaylists()
        assertEquals("the token is kept for an hour", 1, asked.count { it.first.encodedPath == "/token" })
        now = now.plusSeconds(3590)
        youTube.myPlaylists()
        assertEquals(2, asked.count { it.first.encodedPath == "/token" })

        answers.remove("/youtube/v3/playlists")
        assertEquals("an account that never used YouTube", Outcome.Success(emptyList<YouTubePlaylist>()), youTube.myPlaylists())
    }

    @Test
    fun aPrivatePlaylistInItsOrderAndWithoutWhatIsGone() = runBlocking {
        connected()
        val ids = (1..60).map { "v$it" }
        answers["/youtube/v3/playlists"] = { playlists(playlist("PL1", "Privada", 61)) }
        answers["/youtube/v3/playlistItems"] = { request ->
            assertEquals("PL1", request.url.queryParameter("playlistId"))
            val second = request.url.queryParameter("pageToken") != null
            val page = if (second) ids.drop(50) + "v1" else ids.take(50)
            playlists(*page.map { """{"contentDetails":{"videoId":"$it"}}""" }.toTypedArray(), next = if (second) null else "p2")
        }
        answers["/youtube/v3/videos"] = { request ->
            val page = request.url.queryParameter("id")!!.split(',')
            assertTrue("as many as Google takes", page.size <= 50)
            playlists(
                *(page - "v2").reversed().map {
                    """{"id":"$it","snippet":{"title":"T $it","channelTitle":"Sello"},"contentDetails":{"duration":"${if (it == "v3") "P0D" else "PT1H2M3S"}"}}"""
                }.toTypedArray(),
            )
        }
        val list = (GoogleYouTube(account(), http, endpoints).playlist("PL1") as Outcome.Success<VideoList>).value
        assertEquals("Privada", list.title)
        assertEquals(ids - "v2", list.videos.map { it.id })
        assertEquals(Video("v1", "T v1", "Sello", 3723.0), list.videos[0])
        assertEquals("a live stream", null, list.videos[1].durationSecs)
    }

    @Test
    fun aPlaylistTheUserCantSeeIsNotFound() = runBlocking {
        connected()
        answers["/youtube/v3/playlists"] = { playlists() }
        assertEquals(Outcome.Failure(AppError.NotFound), GoogleYouTube(account(), http, endpoints).playlist("PLx"))
    }

    @Test
    fun aPermissionTakenBackIsNoticed() = runBlocking {
        connected()
        val account = account()
        val youTube = GoogleYouTube(account, http, endpoints)
        answers["/youtube/v3/playlists"] = { json("""{"error":{"code":401}}""", 401) }
        assertEquals("with a new token too", Outcome.Failure(AppError.YouTubeSignIn), youTube.myPlaylists())
        assertTrue(account.isConnected())

        answers["/token"] = { json("""{"error":"invalid_grant","error_description":"Token has been expired or revoked."}""", 400) }
        assertEquals(Outcome.Failure(AppError.YouTubeSignIn), youTube.myPlaylists())
        assertFalse(account.isConnected())

        connected()
        answers["/token"] = { json("oops", 503) }
        assertNotEquals(Outcome.Failure(AppError.YouTubeSignIn), youTube.myPlaylists())
        assertTrue("Google being down is not a no", account.isConnected())
    }

    @Test
    fun disconnectingTellsGoogleButDoesNotDependOnIt() = runBlocking {
        for (code in listOf(200, 500)) {
            connected()
            answers["/revoke"] = { json("{}", code) }
            account().disconnect()
            assertFalse(account().isConnected())
            assertEquals("r0", asked.last().second["token"])
        }
    }
}
