package com.beatvault.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.sessionManager
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.session.StoredSession
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.IOException

/** Milestone M5: what the player asks the server for, and what it doesn't have to. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class TrackAudioTest {
    @get:Rule val folder = TemporaryFolder()

    private val audio = ByteArray(200_000) { (it * 31).toByte() }
    private val server = MockWebServer()
    private lateinit var cache: SimpleCache
    private val sessions = sessionManager(StoredSession("https://unused.test", "dj", token = "t1", userId = "u1"), MainScope())

    @Before
    fun setUp() {
        runBlocking { sessions.load() }
        cache = SimpleCache(folder.newFolder(), NoOpCacheEvictor(), StandaloneDatabaseProvider(ApplicationProvider.getApplicationContext()))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath != "/tracks/aa11/raw") return MockResponse.Builder().code(404).build()
                val range = Regex("bytes=(\\d+)-(\\d*)").matchEntire(request.headers["Range"].orEmpty())
                val from = range?.groupValues?.get(1)?.toInt() ?: 0
                val to = range?.groupValues?.get(2)?.toIntOrNull() ?: audio.lastIndex
                return MockResponse.Builder()
                    .code(if (range == null) 200 else 206)
                    .addHeader("Content-Range", "bytes $from-$to/${audio.size}")
                    .body(Buffer().write(audio, from, to - from + 1))
                    .build()
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        cache.release()
        server.close()
    }

    private fun source(base: () -> HttpUrl? = { server.url("/") }) =
        TrackAudio(OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build(), cache, base).dataSourceFactory().createDataSource()

    private fun read(hash: String, from: Long, length: Long): ByteArray {
        val source = source()
        try {
            source.open(DataSpec(TrackAudio.uri(hash), from, length))
            return DataSourceUtil.readToEnd(source)
        } finally {
            source.close()
        }
    }

    @Test
    fun readsFromTheServerAsTheUserAndOnlyThePartNeeded() {
        assertArrayEquals(audio.copyOfRange(150_000, 160_000), read("aa11", 150_000, 10_000))
        val request = server.takeRequest()
        assertEquals("Bearer t1", request.headers["Authorization"])
        assertEquals("bytes=150000-159999", request.headers["Range"])
    }

    @Test
    fun whatWasPlayedIsNotDownloadedAgain() {
        read("aa11", 0, 100_000)
        assertEquals(1, server.requestCount)
        assertArrayEquals(audio.copyOfRange(20_000, 90_000), read("aa11", 20_000, 70_000))
        assertEquals(1, server.requestCount)

        server.close() // out of range of the server, what there is still plays
        assertArrayEquals(audio.copyOfRange(0, 100_000), read("aa11", 0, 100_000))
    }

    @Test
    fun failsWithoutATrackOrASession() {
        assertEquals(404, assertThrows(InvalidResponseCodeException::class.java) { read("bb22", 0, 10) }.responseCode)
        assertThrows(IOException::class.java) { source { null }.open(DataSpec(TrackAudio.uri("aa11"))) }
    }
}
