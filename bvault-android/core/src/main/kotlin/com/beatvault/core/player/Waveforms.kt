package com.beatvault.core.player

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.WaveformDto

/** A track at a glance: how loud it is along its length, and what of. All lists have the same size, values from 0 to 1. */
data class Waveform(
    val height: List<Float>,
    val low: List<Float>,
    val mid: List<Float>,
    val high: List<Float>,
)

interface Waveforms {
    /** Null if there is none: not analyzed, or no connection. The player works without it. */
    suspend fun waveform(hash: String): Waveform?
}

class ServerWaveforms(private val api: SessionApi) : Waveforms {
    /** Going back and forth in a queue shouldn't ask again. They never change. */
    private val recent = object : LinkedHashMap<String, Waveform>(0, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Waveform>) = size > KEPT
    }

    override suspend fun waveform(hash: String): Waveform? {
        synchronized(recent) { recent[hash] }?.let { return it }
        val found = (api.call { waveform(hash) } as? Outcome.Success)?.value?.toModel() ?: return null
        synchronized(recent) { recent[hash] = found }
        return found
    }

    private companion object {
        const val KEPT = 50
    }
}

private const val FULL_SCALE = 127f

private fun WaveformDto.toModel(): Waveform? {
    val size = height.size
    if (size == 0 || low.size != size || mid.size != size || high.size != size) return null
    fun List<Int>.scaled() = map { (it / FULL_SCALE).coerceIn(0f, 1f) }
    return Waveform(height.scaled(), low.scaled(), mid.scaled(), high.scaled())
}
