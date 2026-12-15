package com.beatvault.app

import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.playback.NowPlaying
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.Scrubber
import com.beatvault.core.library.Track
import kotlinx.coroutines.flow.MutableStateFlow

fun playing(hash: String, durationMs: Long = 360_000, bpm: Double? = 128.0, index: Int = 0, queueSize: Int = 3) =
    PlayerState(NowPlaying(hash, "Track $hash", bpm, durationMs, index, queueSize), isPlaying = true, hasNext = true)

class FakeScrubber : Scrubber {
    /** What was asked for, in order. */
    val done = mutableListOf<String>()
    override fun start(hash: String, timeMs: Double, exact: Boolean) { done += "start $hash $timeMs $exact" }
    override fun prepare(hash: String, timeMs: Double) = Unit
    override fun move(timeMs: Double) { done += "move $timeMs" }
    override fun stop() { done += "stop" }
    override fun release() { done += "release" }
}

class FakeMusicPlayer : MusicPlayer {
    override val state = MutableStateFlow(PlayerState())
    override var positionMs = 0L

    /** Hashes of the queue and of the track to start with. */
    val played = mutableListOf<Pair<List<String>, String>>()
    val seeks = mutableListOf<Long>()

    override fun play(tracks: List<Track>, start: Int) {
        played += tracks.map { it.hash } to tracks[start].hash
        state.value = playing(tracks[start].hash)
    }
    override fun togglePlaying() { state.value = state.value.copy(isPlaying = !state.value.isPlaying) }
    override fun setPlaying(playing: Boolean) { state.value = state.value.copy(isPlaying = playing) }
    override fun seekTo(positionMs: Long) { seeks += positionMs }
    var quick = false
    override fun quickStart(wanted: Boolean) { quick = wanted }
    override fun next() = Unit
    override fun previous() = Unit
    override fun toggleShuffle() = Unit
    override fun cycleRepeat() = Unit
}
