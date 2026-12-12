package com.beatvault.engine.hash

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Milestone M0: the app mints exactly the hashes the server does. The fixture is
 * a copy of `bvault-app/crates/bvault-hash/fixtures/hash_vectors.json`; inputs
 * are rebuilt here with the same LCG, so no binary fixtures are shipped.
 */
class ContentHashTest {

    @Serializable
    private data class Vector(val size: Int, val sample_hash: String, val full_hash: String)

    @Serializable
    private data class Fixture(val generator: String, val vectors: List<Vector>)

    private val fixture: Fixture by lazy {
        val text = javaClass.getResource("/hash_vectors.json")!!.readText()
        Json.decodeFromString(Fixture.serializer(), text)
    }

    private fun lcgBytes(len: Int): ByteArray {
        var state = 0x9e3779b97f4a7c15uL.toLong()
        return ByteArray(len) {
            state = state * 6364136223846793005L + 1442695040888963407L
            (state ushr 56).toByte()
        }
    }

    @Test
    fun fixtureUsesKnownGenerator() {
        assertEquals("lcg-v1", fixture.generator)
        assertEquals(7, fixture.vectors.size)
    }

    @Test
    fun sampleHashMatchesRust() {
        for (v in fixture.vectors) {
            assertEquals("size ${v.size}", v.sample_hash, ContentHash.ofBytes(lcgBytes(v.size)))
        }
    }

    @Test
    fun fullHashMatchesRust() {
        for (v in fixture.vectors) {
            assertEquals("size ${v.size}", v.full_hash, ContentHash.fullHash(lcgBytes(v.size)))
        }
    }

    @Test
    fun streamingMatchesOneShotForEveryChunking() {
        for (v in fixture.vectors) {
            val data = lcgBytes(v.size)
            for (chunk in intArrayOf(1, 7, 4096, 65536, ContentHash.SAMPLE_BYTES, Int.MAX_VALUE)) {
                val h = ContentHash.Hasher()
                var off = 0
                while (off < data.size) {
                    val n = minOf(chunk, data.size - off)
                    h.update(data, off, n)
                    off += n
                }
                assertEquals(v.size.toLong(), h.length)
                assertEquals("size ${v.size} chunk $chunk", v.sample_hash, h.finish())
            }
            assertEquals(v.sample_hash, ContentHash.ofStream(data.inputStream(), 4096))
        }
    }

    @Test
    fun headOnlyHashMatchesWithoutReadingTheRest() {
        for (v in fixture.vectors) {
            val data = lcgBytes(v.size)
            val headLen = minOf(v.size, ContentHash.SAMPLE_BYTES)
            assertEquals(v.sample_hash, ContentHash.ofHead(data.copyOf(headLen), headLen, v.size.toLong()))
        }
    }

    @Test
    fun hexIsZeroPaddedLowercase() {
        assertEquals("0000000012345678", ContentHash.toHex(0x12345678))
        assertEquals("ffffffffffffffff", ContentHash.toHex(-1))
    }
}
