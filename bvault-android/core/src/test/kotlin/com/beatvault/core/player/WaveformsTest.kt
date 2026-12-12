package com.beatvault.core.player

import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.network.ApiProvider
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Milestone M5. */
class WaveformsTest {
    private val server = MockWebServer()
    private val sessions = SessionManager(
        InMemoryDataStore<StoredSession?>(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1")),
        testScope(),
    )
    private lateinit var waveforms: Waveforms

    @Before
    fun setUp() {
        server.start()
        waveforms = ServerWaveforms(SessionApi(ApiProvider(OkHttpClient(), ApiProvider.defaultJson) { server.url("/") }, sessions))
    }

    @After
    fun tearDown() = server.close()

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun isScaledAndAskedForOnce() = runBlocking {
        answer("""{"height":[127,0],"low":[127,0],"mid":[0,0],"high":[0,127]}""")
        val waveform = waveforms.waveform("aa")!!
        assertEquals(listOf(1f, 0f), waveform.height)
        assertEquals(listOf(0f, 1f), waveform.high)
        assertEquals("/tracks/aa/waveform", server.takeRequest().url.encodedPath)

        assertEquals(waveform, waveforms.waveform("aa"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anAbsentOrOddOneIsNoWaveformAndIsAskedForAgain() = runBlocking {
        answer("""{"error":"not found"}""", 404)
        assertNull(waveforms.waveform("aa"))
        answer("""{"height":[1,2],"low":[1],"mid":[1,2],"high":[1,2]}""")
        assertNull(waveforms.waveform("aa"))
        answer("""{"height":[],"low":[],"mid":[],"high":[]}""")
        assertNull(waveforms.waveform("aa"))
        answer("""{"height":[1],"low":[1],"mid":[1],"high":[1]}""")
        assertEquals(1, waveforms.waveform("aa")!!.height.size)
    }
}
