package com.beatvault.core.player

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import kotlin.math.sqrt

/**
 * A track's sound drawn in columns, [COLUMNS_PER_SECOND] of them: how loud it is, and
 * how much of that are bass, mids and highs.
 */
class Waveform(private val packed: ByteArray) {
    val size: Int = packed.size / 2
    val durationMs: Double get() = size * 1000.0 / COLUMNS_PER_SECOND

    private fun column(i: Int) = (packed[2 * i].toInt() and 0xFF shl 8) or (packed[2 * i + 1].toInt() and 0xFF)

    /** From 0 to 1. The file has it squared, and rekordbox's screen doesn't. */
    fun height(i: Int): Float = HEIGHTS[column(i) shr 2 and 31]

    /** Against each other, from 0 to 7 each: the one that leads has 7. */
    fun low(i: Int): Int = column(i) shr 13 and 7
    fun mid(i: Int): Int = column(i) shr 10 and 7
    fun high(i: Int): Int = column(i) shr 7 and 7

    companion object {
        const val COLUMNS_PER_SECOND = 150
        private val HEIGHTS = FloatArray(32) { sqrt(it / 31f) }
    }
}

interface Waveforms {
    /** Null if there is none: not analyzed, or no connection. The player works without it. */
    suspend fun waveform(hash: String): Waveform?
}

class ServerWaveforms(private val api: SessionApi) : Waveforms {
    /** Going back and forth in a queue shouldn't ask again. About 100 KB each. */
    private val recent = object : LinkedHashMap<String, Waveform>(0, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Waveform>) = size > KEPT
    }

    override suspend fun waveform(hash: String): Waveform? {
        synchronized(recent) { recent[hash] }?.let { return it }
        val packed = (api.call { waveform(hash).bytes() } as? Outcome.Success)?.value ?: return null
        if (packed.size < 2) return null
        return Waveform(packed).also { synchronized(recent) { recent[hash] = it } }
    }

    private companion object {
        const val KEPT = 50
    }
}
