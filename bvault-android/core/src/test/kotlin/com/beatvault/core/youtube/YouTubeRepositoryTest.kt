package com.beatvault.core.youtube

import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.google.BrowserGoogleAccount
import com.beatvault.core.google.GoogleClient
import com.beatvault.core.google.GoogleYouTube
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.AuthInterceptor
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

/** Milestones M12a and M12b: the app's half of the download contract with the gateway. */
class YouTubeRepositoryTest {
    private val server = MockWebServer()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    private lateinit var youTube: YouTubeRepository

    /** Nobody has given permission: see GoogleAccountTest for when they have. */
    private val google = GoogleYouTube(BrowserGoogleAccount(GoogleClient("id", "s"), InMemoryDataStore(null), OkHttpClient()), OkHttpClient())

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
        youTube = ServerYouTubeRepository(SessionApi(ApiProvider(client, ApiProvider.defaultJson) { server.url("/") }, sessions), google)
    }

    @After
    fun tearDown() = server.close()

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private val found = """[
        {"title":"Solar Drift","url":"https://yt/1","duration_secs":372,"uploader":"Label","thumbnail":null,"video_id":"aaaaaaaaaaa"},
        {"title":"Solar Drift","url":"https://yt/1","duration_secs":372,"uploader":"Label","thumbnail":null,"video_id":"aaaaaaaaaaa"},
        {"title":"Live set","url":"https://yt/2","duration_secs":null,"uploader":"Unknown","thumbnail":null,"video_id":"bbbbbbbbbbb"}]"""

    @Test
    fun searchResultsAreUniqueAndOmitWhatIsUnknown() = runBlocking {
        answer(found)
        assertEquals(
            listOf(Video("aaaaaaaaaaa", "Solar Drift", "Label", 372.0), Video("bbbbbbbbbbb", "Live set")),
            youTube.search(" solar & drift ").value(),
        )
        assertEquals("solar & drift", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun aLinkIsDescribedOnlyByItsOwnVideo() = runBlocking {
        answer(found)
        assertEquals("Live set", youTube.describe("bbbbbbbbbbb").value().title)
        answer(found)
        assertEquals("not another one's title", Video("ccccccccccc"), youTube.describe("ccccccccccc").value())
    }

    @Test
    fun downloadSendsWhatTheServerNeedsToFinishAlone() = runBlocking {
        answer("""{"job_id":7,"status":"accepted"}""")
        assertEquals(Outcome.Success(Unit), youTube.retry("https://yt/1", "Solar Drift", listOf("p1")))
        val request = server.takeRequest()
        assertEquals("POST /ingest/ytdlp", "${request.method} ${request.url.encodedPath}")
        assertEquals("""{"url":"https://yt/1","title":"Solar Drift","playlist_ids":["p1"]}""", request.body!!.utf8())
    }

    @Test
    fun manyVideosAreOneRequest() = runBlocking {
        answer("""{"queued":1,"reused":2,"unknown":3}""")
        val videos = listOf(Video("aaaaaaaaaaa", "A"), Video("bbbbbbbbbbb"))
        assertEquals(DownloadSummary(started = 1, reused = 2, notFiled = 3), youTube.download(videos, listOf("p1")).value())
        val request = server.takeRequest()
        assertEquals("POST /ingest/ytdlp/batch", "${request.method} ${request.url.encodedPath}")
        assertEquals(
            """{"videos":[{"url":"https://www.youtube.com/watch?v=aaaaaaaaaaa","title":"A"},""" +
                """{"url":"https://www.youtube.com/watch?v=bbbbbbbbbbb"}],"playlist_ids":["p1"]}""",
            request.body!!.utf8(),
        )
    }

    @Test
    fun withoutPermissionAPlaylistIsReadByTheServer() = runBlocking {
        answer("""{"title":"Set","url":"u","entries":$found}""")
        val url = "https://www.youtube.com/playlist?list=PL1"
        val list = youTube.playlist(url).value()
        assertEquals("Set" to listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), list.title to list.videos.map { it.id })
        assertEquals(url, server.takeRequest().url.queryParameter("url"))

        answer("""{"error":"sign in"}""", 412)
        assertEquals(Outcome.Failure(AppError.YouTubeSignIn), youTube.playlist(url))
        assertEquals(Outcome.Failure(AppError.YouTubeSignIn), youTube.myPlaylists())
    }

    @Test
    fun theAccountIsLentAndTakenBack() = runBlocking {
        val account = ServerYouTubeAccount(SessionApi(ApiProvider(OkHttpClient(), ApiProvider.defaultJson) { server.url("/") }, sessions))
        for ((status, expected) in listOf(
            "ok" to YouTubeAccount.Status.Connected,
            "expired" to YouTubeAccount.Status.Expired,
            "missing" to YouTubeAccount.Status.Missing,
        )) {
            answer("""{"status":"$status","checked_at":null}""")
            assertEquals(expected, account.status().value())
            server.takeRequest()
        }
        answer("") // the server answers with an empty body
        assertEquals(Outcome.Success(Unit), account.connect("cookies"))
        assertEquals("""{"cookies_txt":"cookies"}""", server.takeRequest().body!!.utf8())
        answer("""{"error":"internal error"}""", 500)
        assertEquals(Outcome.Failure(AppError.Server(500, "internal error")), account.connect("cookies"))
        server.takeRequest()
        answer("", 204)
        assertEquals(Outcome.Success(Unit), account.disconnect())
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun everyStageFromQueuedToReady() = runBlocking {
        fun job(id: Int, status: String, rest: String = "") =
            """{"job_id":$id,"url":"https://www.youtube.com/watch?v=aaaaaaaaaa$id","title":"Asked","status":"$status",
                "created_at":"2026-12-12T10:00:00Z"$rest}"""
        fun track(analysis: String) =
            ""","track":{"hash":"h","title":"Real","added_at":"2026-12-12T10:00:00Z","analysis_status":"$analysis"}"""
        answer(
            listOf(
                job(1, "pending"),
                job(2, "running"),
                job(3, "succeeded", track("pending")),
                job(4, "succeeded", track("running")),
                job(5, "succeeded", track("analyzed")),
                job(6, "succeeded", track("failed")),
                job(7, "succeeded", ""","track":null"""),
                job(8, "dead", ""","error":"Private video","playlists":[{"id":"p1","name":"Techno"}]"""),
            ).joinToString(",", "[", "]"),
        )

        val downloads = youTube.downloads().value()

        assertEquals(
            listOf(
                DownloadStage.Queued, DownloadStage.Downloading, DownloadStage.Analyzing, DownloadStage.Analyzing,
                DownloadStage.Ready, DownloadStage.AnalysisFailed, DownloadStage.Ready, DownloadStage.Failed,
            ),
            downloads.map { it.stage },
        )
        assertEquals("Asked", downloads[0].title)
        assertEquals("the track's title wins", "Real", downloads[4].title)
        assertEquals("aaaaaaaaaa1", downloads[0].videoId)
        assertEquals("Private video", downloads[7].error)
        assertEquals(listOf(Download.Target("p1", "Techno")), downloads[7].playlists)
    }

    @Test
    fun knowsWhatWasDownloadedBefore() = runBlocking {
        answer("""["https://www.youtube.com/watch?v=aaaaaaaaaaa","https://youtu.be/bbbbbbbbbbb","https://soundcloud.com/x/y"]""")
        assertEquals(setOf("aaaaaaaaaaa", "bbbbbbbbbbb"), youTube.downloadedVideoIds().value())
    }

    @Test
    fun aServerWithoutTheServiceSaysSo() = runBlocking {
        answer("""{"error":"yt-dlp service not configured"}""", 400)
        assertEquals(Outcome.Failure(AppError.BadRequest("yt-dlp service not configured")), youTube.search("x"))
    }
}
