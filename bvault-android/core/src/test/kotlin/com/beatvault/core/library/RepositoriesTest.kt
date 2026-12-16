package com.beatvault.core.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import com.beatvault.core.testScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Milestone M4: stale-while-revalidate over a fake server and a real SQLite. */
@RunWith(AndroidJUnit4::class)
class RepositoriesTest {

    private val server = MockWebServer()
    private val cache = Room
        .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryCache::class.java)
        .build()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    private lateinit var library: LibraryRepository
    private lateinit var playlists: PlaylistRepository

    private val tracks = CopyOnWriteArrayList(listOf("a", "b", "c"))
    private val requests = CopyOnWriteArrayList<String>()

    /** Answers a request instead of the happy path, unless it returns null. */
    @Volatile
    private var intercept: (RecordedRequest) -> MockResponse? = { null }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.url.encodedPath}"
                return intercept(request) ?: happyPath(request)
            }
        }
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
        val api = SessionApi(ApiProvider(client, ApiProvider.defaultJson) { server.url("/") }, sessions)
        library = CachedLibraryRepository(api, cache.dao(), pageSize = 2)
        playlists = CachedPlaylistRepository(api, cache.dao())
    }

    @After
    fun tearDown() {
        server.close()
        cache.close()
    }

    @Test
    fun recentMeansTheLastSevenDays() = runBlocking {
        val api = SessionApi(ApiProvider(OkHttpClient(), ApiProvider.defaultJson) { server.url("/") }, sessions)
        library.refresh() // all added on December 1 at 10:00
        suspend fun on(now: String) = CachedLibraryRepository(api, cache.dao(), now = { Instant.parse(now) })
            .tracks(TrackFilter(onlyRecent = true)).first().size
        assertEquals(3, on("2026-12-08T09:59:00Z"))
        assertEquals(0, on("2026-12-08T10:01:00Z"))
    }

    private fun happyPath(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        return when {
            path == "/tracks" -> {
                val limit = request.url.queryParameter("limit")!!.toInt()
                val offset = request.url.queryParameter("offset")!!.toInt()
                json(tracks.drop(offset).take(limit).joinToString(",", "[", "]", transform = ::trackJson))
            }
            path == "/playlists" && request.method == "GET" -> json("[${playlistJson("Techno")}]")
            path == "/playlists" -> json("""{"id":"p1"}""")
            path == "/playlists/p1/tracks" -> json("[${trackJson("b")},${trackJson("a")}]")
            request.method == "PATCH" -> json(playlistJson("Peak time"))
            else -> MockResponse(code = 204)
        }
    }

    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()

    private fun trackJson(hash: String) =
        """{"hash":"$hash","title":"Track $hash","added_at":"2026-12-01T10:00:00.123456Z","duration_secs":372.5,
            "bpm":128.0,"bitrate":320,"size_bytes":14900000,"format":"mp3","analysis_status":"analyzed"}"""

    private fun playlistJson(name: String) =
        """{"id":"p1","name":"$name","description":null,"created_at":"2026-12-01T10:00:00Z",
            "updated_at":"2026-12-01T10:00:00Z","user_id":"u1","track_count":2}"""

    private suspend fun cachedTracks() = library.tracks(TrackFilter()).first().map { it.hash }

    private fun assertFails(error: AppError, result: Outcome<Unit>) = assertEquals(Outcome.Failure(error), result)

    @Test
    fun refreshReadsEveryPageAndDropsRemovedTracks() = runBlocking {
        assertEquals(Outcome.Success(Unit), library.refresh())
        assertEquals(listOf("a", "b", "c"), cachedTracks())
        assertEquals(listOf("GET /tracks", "GET /tracks"), requests)

        tracks.remove("b")
        library.refresh()
        assertEquals(listOf("a", "c"), cachedTracks())
    }

    @Test
    fun aFailedRefreshReportsTheErrorAndKeepsTheCache() = runBlocking {
        library.refresh()
        tracks.clear()

        intercept = { json("""{"error":"boom"}""", 500) }
        assertFails(AppError.Server(500, "boom"), library.refresh())
        assertEquals(listOf("a", "b", "c"), cachedTracks())

        server.close()
        assertFails(AppError.Network, library.refresh())
        assertEquals("readable offline", listOf("a", "b", "c"), cachedTracks())
    }

    @Test
    fun aRefreshCutHalfwayDropsNothing() = runBlocking {
        library.refresh()
        intercept = { if (it.url.queryParameter("offset") == "2") json("", 503) else null }
        assertFails(AppError.Server(503, null), library.refresh())
        assertEquals(listOf("a", "b", "c"), cachedTracks())
    }

    @Test
    fun anAnswerForASessionThatEndedIsDiscarded() = runBlocking {
        intercept = {
            runBlocking { sessions.save(sessions.session.value!!.loggedOut()) }
            null
        }
        assertFails(AppError.Unauthorized, library.refresh())
        assertTrue(cachedTracks().isEmpty())
    }

    @Test
    fun playlistTracksKeepTheServersOrder() = runBlocking {
        playlists.refresh()
        playlists.refreshTracks("p1")
        assertEquals(listOf("b", "a"), playlists.tracks("p1").first().map { it.hash })
        assertEquals(Playlist("p1", "Techno", 2), playlists.playlists().first().single())
    }

    @Test
    fun createSendsTheNameTrimmedAndRefreshes() = runBlocking {
        var body = ""
        intercept = { if (it.method == "POST") null.also { _ -> body = it.body!!.utf8() } else null }
        assertEquals(Outcome.Success("p1"), playlists.createOrExtend(" Techno ", listOf("a", "b")))
        assertEquals("""{"name":"Techno","hashes":["a","b"]}""", body)
        assertEquals(1, playlists.playlists().first().size)
    }

    @Test
    fun renameAndRemoveUpdateTheCache() = runBlocking {
        playlists.refresh()
        playlists.refreshTracks("p1")

        playlists.rename("p1", "Peak time")
        assertEquals("Peak time", playlists.playlist("p1").first()?.name)

        playlists.removeTracks("p1", listOf("b"))
        assertEquals(listOf("a"), playlists.tracks("p1").first().map { it.hash })
        assertEquals(1, playlists.playlist("p1").first()?.trackCount)
        assertTrue("the track stays in the library", "b" in cachedTracks())
    }

    @Test
    fun deleteRemovesThePlaylistOnlyIfTheServerAgrees() = runBlocking {
        playlists.refresh()

        intercept = { json("""{"error":"boom"}""", 500) }
        assertFails(AppError.Server(500, "boom"), playlists.delete("p1"))
        assertEquals(1, playlists.playlists().first().size)

        intercept = { null }
        assertEquals(Outcome.Success(Unit), playlists.delete("p1"))
        assertNull(playlists.playlist("p1").first())
    }

    @Test
    fun renameToATakenNameIsAConflict() = runBlocking {
        playlists.refresh()
        intercept = { json("""{"error":"a playlist with that name already exists"}""", 409) }
        assertFails(
            AppError.Conflict("a playlist with that name already exists"),
            playlists.rename("p1", "House"),
        )
        assertEquals("Techno", playlists.playlist("p1").first()?.name)
    }

    @Test
    fun toleratesServersWithoutAnalysisStatusAndOddValues() = runBlocking {
        intercept = {
            json(
                """[{"hash":"x","title":null,"added_at":"2026-12-01T10:00:00Z","bpm":120.0}]""",
            ).takeIf { _ -> it.url.queryParameter("offset") == "0" }
        }
        assertEquals(Outcome.Success(Unit), library.refresh())
        assertEquals(AnalysisStatus.Analyzed, library.tracks(TrackFilter()).first().single().status)

        intercept = { json("""[{"hash":"y","added_at":"not a date","analysis_status":"quantum","quality":"odd"}]""") }
        // A quality in a shape this app doesn't know is no quality, and nothing else is lost.
        assertEquals(Outcome.Success(Unit), library.refresh())
        val odd = library.tracks(TrackFilter()).first().single()
        assertEquals(AnalysisStatus.Pending, odd.status)
        assertEquals(null, odd.quality)
    }

    @Test
    fun keepsWhatTheSoundIsWorth() = runBlocking {
        intercept = {
            json(
                """[{"hash":"x","added_at":"2026-12-01T10:00:00Z","bpm":120.0,"bitrate":320,
                    "quality":{"sounds_like":{"kind":"lossy","codec":"mp3","kbps":128},
                    "claims":{"kind":"lossless"},"cutoff_hz":16812,"sample_rate":96000,
                    "real_sample_rate":44100,"bits":24,"real_bits":16,"fake_stereo":true,
                    "clipped":37,"reaches_320":false,"something_new":1}},
                   {"hash":"o","added_at":"2026-12-01T10:00:00Z",
                    "quality":{"sounds_like":{"kind":"opus"},"claims":{"kind":"lossy","codec":"mp3","kbps":320}}}]""",
            ).takeIf { _ -> it.url.queryParameter("offset") == "0" }
        }
        assertEquals(Outcome.Success(Unit), library.refresh())
        val tracks = library.tracks(TrackFilter()).first().associateBy { it.hash }
        assertEquals(Sound.Opus, tracks.getValue("o").quality?.soundsLike)
        val quality = tracks.getValue("x").quality
        assertEquals(
            SoundQuality(
                soundsLike = Sound.Lossy("mp3", 128),
                claims = Sound.Lossless,
                cutoffHz = 16_812,
                sampleRate = 96_000,
                realSampleRate = 44_100,
                bits = 24,
                realBits = 16,
                fakeStereo = true,
                clipped = 37,
                reaches320 = false,
            ),
            quality,
        )
    }
}
