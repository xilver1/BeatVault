package com.beatvault.app.dj

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The key detector against keys other DJ software found, on songs that aren't in the repo:
 * only when BV_KEY_EVAL names a folder of mono 32-bit float files at 11025 Hz (n.f32, as
 * `ffmpeg -ac 1 -ar 11025 -f f32le` makes them) and a truth.tsv of "n<TAB>key". It prints how
 * many it gets, and how many more it gets to a key that mixes with the right one.
 */
class KeyEvalTest {
    @Test
    fun againstKnownKeys() {
        val dir = System.getenv("BV_KEY_EVAL")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        var right = 0
        var close = 0
        var all = 0
        for (line in File(dir, "truth.tsv").readLines().filter { it.isNotBlank() }) {
            val (n, text) = line.split('\t')
            val want = MusicalKey.parse(text) ?: continue
            val bytes = File(dir!!, "$n.f32").readBytes()
            val mono = FloatArray(bytes.size / 4)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(mono)
            val got = KeyDetector.detect(mono, 11_025)
            all++
            if (got == want) right++ else if (got != null && got.fits(want)) close++
            println("$n: want ${want.camelot}, got ${got?.camelot}")
        }
        println("Keys: $right right, $close more that mix, of $all")
    }
}
