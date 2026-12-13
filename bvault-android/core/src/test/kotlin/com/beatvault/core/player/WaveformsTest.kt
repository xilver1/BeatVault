package com.beatvault.core.player

import com.beatvault.core.ServerTest
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Milestones M5 and M20. */
class WaveformsTest : ServerTest() {
    private val waveforms = ServerWaveforms(api)

    private fun answer(vararg bytes: Int) = server.enqueue(
        MockResponse.Builder().body(Buffer().apply { bytes.forEach { writeByte(it) } }).build(),
    )

    @Test
    fun isUnpackedAndAskedForOnce() = runBlocking {
        // Full height with only bass, then a quarter of it with mids and highs.
        answer(0b1110_0000, 0b0111_1100, 0b0001_1110, 0b1000_1000)
        val waveform = waveforms.waveform("aa")!!
        assertEquals("GET /tracks/aa/waveform/detail", nextRequest())
        assertEquals(2, waveform.size)
        assertEquals(listOf(7, 0, 0), listOf(waveform.low(0), waveform.mid(0), waveform.high(0)))
        assertEquals(listOf(0, 7, 5), listOf(waveform.low(1), waveform.mid(1), waveform.high(1)))
        assertEquals(1f, waveform.height(0))
        assertEquals(0.254f, waveform.height(1), 0.001f) // 2 of 31, squared in the file

        assertSame(waveform, waveforms.waveform("aa"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anAbsentOneIsAskedForAgain() = runBlocking {
        answer("""{"error":"not found"}""", 404)
        assertNull(waveforms.waveform("aa"))
        answer()
        assertNull(waveforms.waveform("aa"))
        answer(0, 0)
        assertEquals(1, waveforms.waveform("aa")!!.size)
    }
}
