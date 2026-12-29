package com.beatvault.core.soundcloud

import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.downloads.DownloadProblem
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import com.beatvault.core.testScope
import com.beatvault.core.youtube.DownloadSummary
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Milestone M25: the app's half of SoundCloud, read and downloaded through the server. */
class SoundCloudTest {
    private val server = MockWebServer()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    private lateinit var soundCloud: SoundCloud

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
        soundCloud = ServerSoundCloud(SessionApi(ApiProvider(client, ApiProvider.defaultJson) { server.url("/") }, sessions))
    }

    @After
    fun tearDown() = server.close()

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private val page = """{"tracks":[
        {"url":"https://soundcloud.com/a/one","title":"One","artist":"A","duration_seconds":300.5,"artwork_url":null,"quality":"original","external_download":null},
        {"url":"https://soundcloud.com/a/one","title":"One","artist":"A","duration_seconds":300.5,"artwork_url":null,"quality":"original","external_download":null},
        {"url":"https://soundcloud.com/b/two","title":"Two","artist":null,"duration_seconds":null,"artwork_url":"https://i1.sndcdn.com/x-t300x300.jpg","quality":"drm","external_download":"https://hypeddit.com/x"}
    ],"next":"https://api-v2.soundcloud.com/users/1/track_likes?offset=2"}"""

    @Test
    fun likesComeAPageAtATimeEachTrackOnce() = runBlocking {
        answer(page)
        val first = soundCloud.likes().value()
        assertEquals(listOf("One", "Two"), first.tracks.map { it.title })
        assertEquals(SoundCloudQuality.Original, first.tracks[0].quality)
        assertFalse(first.tracks[1].quality.downloadable)
        assertEquals("https://hypeddit.com/x", first.tracks[1].externalDownload)
        assertNull(server.takeRequest().url.queryParameter("next"))

        answer("""{"tracks":[],"next":null}""")
        assertNull(soundCloud.likes(first.next).value().next)
        assertEquals(first.next, server.takeRequest().url.queryParameter("next"))
    }

    @Test
    fun withoutASessionEverythingAsksToSignIn() = runBlocking {
        answer("""{"error":"SoundCloud needs the user to sign in"}""", 428)
        assertEquals(Outcome.Failure(AppError.SoundCloudSignIn), soundCloud.search("breaks"))
        answer("""{"error":"SoundCloud needs the user to sign in"}""", 428)
        assertEquals(Outcome.Failure(AppError.SoundCloudSignIn), soundCloud.playlists())
    }

    @Test
    fun theSessionGoesToTheServerAndComesBackOnlyAsAStatus() = runBlocking {
        for ((status, expected) in listOf(
            "ok" to SoundCloud.Status.Connected,
            "expired" to SoundCloud.Status.Expired,
            "missing" to SoundCloud.Status.Missing,
        )) {
            answer("""{"status":"$status"}""")
            assertEquals(expected, soundCloud.status().value())
            server.takeRequest()
        }
        answer("", 204)
        assertEquals(Outcome.Success(Unit), soundCloud.signIn("2-123456-789-abcdefghijkl"))
        val put = server.takeRequest()
        assertEquals("PUT /auth/soundcloud", "${put.method} ${put.url.encodedPath}")
        assertEquals("""{"token":"2-123456-789-abcdefghijkl"}""", put.body!!.utf8())
        answer("", 204)
        assertEquals(Outcome.Success(Unit), soundCloud.signOut())
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun playlistsAndWhatALinkLeadsTo() = runBlocking {
        answer("""[{"title":"Mine","url":"https://soundcloud.com/me/sets/mine","kind":"own","track_count":3,"artwork_url":null},
            {"title":"Weekly","url":"https://soundcloud.com/discover/sets/weekly::me","kind":"for_you","track_count":null,"artwork_url":null}]""")
        assertEquals(
            listOf(SoundCloudPlaylist.Kind.Own, SoundCloudPlaylist.Kind.ForYou),
            soundCloud.playlists().value().map { it.kind },
        )
        server.takeRequest()
        answer("""{"title":"Mine","url":"https://soundcloud.com/me/sets/mine","tracks":${page.substringAfter("\"tracks\":").substringBefore(",\"next\"")}}""")
        val list = soundCloud.open("https://on.soundcloud.com/AbC12").value()
        assertEquals("Mine" to 2, list.title to list.tracks.size)
        assertEquals("https://on.soundcloud.com/AbC12", server.takeRequest().url.queryParameter("url"))
    }

    @Test
    fun tracksAreDownloadedByTheirPageAndKnownByIt() = runBlocking {
        answer("""{"queued":1,"reused":1,"unknown":0}""")
        val tracks = listOf(SoundCloudTrack("https://soundcloud.com/a/one", "One"), SoundCloudTrack("https://soundcloud.com/b/two", "Two"))
        assertEquals(DownloadSummary(1, 1, 0), soundCloud.download(tracks, listOf("p1")).value())
        val request = server.takeRequest()
        assertEquals("POST /ingest/ytdlp/batch", "${request.method} ${request.url.encodedPath}")
        assertEquals(
            """{"videos":[{"url":"https://soundcloud.com/a/one","title":"One"},{"url":"https://soundcloud.com/b/two","title":"Two"}],"playlist_ids":["p1"]}""",
            request.body!!.utf8(),
        )
        answer("""["https://www.youtube.com/watch?v=aaaaaaaaaaa","https://soundcloud.com/a/one","https://soundcloud.com/a/sets/x"]""")
        assertEquals(setOf("https://soundcloud.com/a/one"), soundCloud.downloadedUrls().value())
    }

    @Test
    fun theSessionIsTakenFromTheWindowsCookies() {
        assertNull(soundCloudTokenOf(null))
        assertNull(soundCloudTokenOf("sc_anonymous_id=123; datadome=abc"))
        assertEquals("2-123456-789-abcdefghijkl", soundCloudTokenOf("sc_anonymous_id=123; oauth_token=2-123456-789-abcdefghijkl; x=1"))
        assertNull("not a look-alike", soundCloudTokenOf("oauth_token_x=2-123456-789-abcdefghijkl"))
        assertNull("not an empty one", soundCloudTokenOf("oauth_token="))
    }

    @Test
    fun linksFromItsAppOrPasted() {
        assertEquals("https://soundcloud.com/a/one", findSoundCloudLink("Escucha esto https://m.soundcloud.com/a/one?si=xyz&utm_source=clipboard"))
        assertEquals("https://soundcloud.com/a/sets/b", findSoundCloudLink("https://soundcloud.com/a/sets/b/"))
        assertEquals("https://on.soundcloud.com/AbC12", findSoundCloudLink("Mira https://on.soundcloud.com/AbC12"))
        assertNull(findSoundCloudLink("https://soundcloud.com.evil.example/a/one"))
        assertNull(findSoundCloudLink("solar drift extended"))
        assertTrue(isSoundCloudTrack("https://soundcloud.com/a/one"))
        assertTrue(isSoundCloudTrack("https://soundcloud.com/a/one/s-SeCrEt"))
        assertFalse(isSoundCloudTrack("https://soundcloud.com/a/sets"))
        assertFalse(isSoundCloudTrack("https://soundcloud.com/a/likes"))
        assertFalse(isSoundCloudTrack("https://soundcloud.com/a"))
    }

    @Test
    fun whySoundCloudGaveNothing() {
        assertEquals(DownloadProblem.SoundCloudSignIn, DownloadProblem.of("SoundCloud: sign in again in the app"))
        assertEquals(DownloadProblem.Protected, DownloadProblem.of("SoundCloud: this track is DRM protected"))
        assertEquals(DownloadProblem.PreviewOnly, DownloadProblem.of("SoundCloud: only a 30-second preview, the track is for Go+"))
        assertEquals(DownloadProblem.Unavailable, DownloadProblem.of("SoundCloud: this track is not available here"))
    }
}
