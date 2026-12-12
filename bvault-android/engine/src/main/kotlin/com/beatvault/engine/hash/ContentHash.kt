package com.beatvault.engine.hash

import net.openhft.hashing.LongHashFunction
import java.io.InputStream

/**
 * Track identity, byte-for-byte compatible with the Rust crate `bvault-hash`:
 * xxh3-64 over the first [SAMPLE_BYTES] of the content followed by the total
 * length as a little-endian u64, rendered as 16 lowercase hex chars.
 *
 * Verified against `bvault-hash/fixtures/hash_vectors.json` (milestone M0).
 */
object ContentHash {
    /** Bytes sampled from the head of the file. Changing it changes every hash. */
    const val SAMPLE_BYTES: Int = 1024 * 1024

    private val xxh3: LongHashFunction = LongHashFunction.xx3()

    /** Identity of a buffer that holds the *whole* file. */
    fun ofBytes(data: ByteArray): String {
        val hasher = Hasher()
        hasher.update(data, 0, data.size)
        return hasher.finish()
    }

    /** Identity of a stream, read to the end. Only the first MiB is kept in memory. */
    fun ofStream(input: InputStream, bufferSize: Int = 64 * 1024): String {
        val hasher = Hasher()
        val buf = ByteArray(bufferSize)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            hasher.update(buf, 0, n)
        }
        return hasher.finish()
    }

    /**
     * Identity of a file whose size is already known (e.g. from a directory
     * listing): only the first MiB has to be read. This is what makes checking
     * an audio file on a USB stick cheap.
     */
    fun ofHead(head: ByteArray, headLength: Int, totalSize: Long): String {
        require(headLength == minOf(totalSize, SAMPLE_BYTES.toLong()).toInt()) {
            "head must hold exactly min(totalSize, 1 MiB) bytes"
        }
        return finish(head, headLength, totalSize)
    }

    /** Plain xxh3-64 of a whole buffer. Used for small rendered export files. */
    fun fullHash(data: ByteArray, offset: Int = 0, length: Int = data.size): String =
        toHex(xxh3.hashBytes(data, offset, length))

    fun toHex(value: Long): String = java.lang.Long.toHexString(value).padStart(16, '0')

    private fun finish(sample: ByteArray, sampleLength: Int, total: Long): String {
        val buf = ByteArray(sampleLength + 8)
        System.arraycopy(sample, 0, buf, 0, sampleLength)
        var v = total
        for (i in 0 until 8) {
            buf[sampleLength + i] = (v and 0xff).toByte()
            v = v ushr 8
        }
        return toHex(xxh3.hashBytes(buf))
    }

    /** Streaming form: feed chunks of any size, then [finish]. */
    class Hasher {
        private val sample = ByteArray(SAMPLE_BYTES)
        private var sampled = 0

        /** Total bytes fed so far. */
        var length: Long = 0
            private set

        fun update(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size) {
            length += count
            if (sampled < SAMPLE_BYTES) {
                val take = minOf(SAMPLE_BYTES - sampled, count)
                System.arraycopy(bytes, offset, sample, sampled, take)
                sampled += take
            }
        }

        fun finish(): String = finish(sample, sampled, length)
    }
}
