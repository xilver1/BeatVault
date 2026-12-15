package com.beatvault.app.playback

import com.beatvault.core.library.Track
import kotlinx.coroutines.flow.StateFlow

/** What the UI needs from the player; the real one runs in [PlaybackService]. */
interface MusicPlayer {
    val state: StateFlow<PlayerState>

    /** Where playback is right now. Moves on its own, unlike [state]. */
    val positionMs: Long

    /** Queues [tracks] and plays them from the one at [start]. */
    fun play(tracks: List<Track>, start: Int)

    /** Pauses or resumes; after a [PlayerState.problem], tries again. */
    fun togglePlaying()
    fun setPlaying(playing: Boolean)
    fun seekTo(positionMs: Long)
    fun next()

    /** Back to the start of the track or, when already there, to the one before. */
    fun previous()
    fun toggleShuffle()

    /** While [wanted], jumps are heard sooner, at the cost of some battery. */
    fun quickStart(wanted: Boolean)

    /** Off, then the whole queue, then this track. */
    fun cycleRepeat()
}

/** The screen's side of the link to the player: there is no use for it off screen. */
interface PlayerConnection {
    fun connect()
    fun release()
}

data class PlayerState(
    /** Null while nothing is queued. */
    val current: NowPlaying? = null,
    val isPlaying: Boolean = false,
    /** Wants to play, but the sound isn't there yet. */
    val isLoading: Boolean = false,
    val hasNext: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val problem: PlaybackProblem? = null,
    /** At the time of the last change: what to show until it moves. */
    val positionMs: Long = 0,
)

data class NowPlaying(
    val hash: String,
    val title: String?,
    val bpm: Double?,
    /** Zero until known. */
    val durationMs: Long,
    /** Place in the queue, from 0. */
    val index: Int,
    val queueSize: Int,
)

enum class RepeatMode { Off, All, One }

enum class PlaybackProblem {
    /** The server can't be reached, and this part of the track isn't on the phone. */
    Network,

    /** Deleted from the library since it was queued. */
    Gone,

    /** Android can't decode it (AIFF, say), or the file is damaged. */
    Unplayable,
}
