package com.beatvault.app.ui.player

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.marks.MarksSender
import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.Scrubber
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.Marks
import com.beatvault.core.marks.MarksRepository
import com.beatvault.core.marks.TrackMarks
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.player.Waveform
import com.beatvault.core.player.Waveforms
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToLong

/** Behind the mini player and the full one. Each thing is only worked out while a screen shows it. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: MusicPlayer,
    private val waveforms: Waveforms,
    private val repository: PlaylistRepository,
    private val marksRepository: MarksRepository,
    private val sender: MarksSender,
    private val scrubber: Scrubber,
) : ViewModel() {
    val state: StateFlow<PlayerState> = player.state

    val positionMs: StateFlow<Long> = player.state
        .flatMapLatest { state ->
            flow {
                emit(state.positionMs)
                // Paused too: it finds out where it really stopped a moment later, and
                // what is marked then has to be what is under the needle.
                while (state.current != null) {
                    delay(TICK_MS)
                    emit(player.positionMs)
                }
            }
        }
        .whileShown(0)

    val waveform: StateFlow<Waveform?> = player.state
        .map { it.current?.hash }
        .distinctUntilChanged()
        .flatMapLatest { hash ->
            flow {
                emit(null) // not the previous track's
                if (hash != null) emit(waveforms.waveform(hash))
            }
        }
        .whileShown(null)

    /** Null until they are known: without a connection, those of a track never opened aren't. */
    val marks: StateFlow<TrackMarks?> = player.state
        .map { it.current?.hash }
        .distinctUntilChanged()
        .flatMapLatest { hash ->
            channelFlow {
                send(null)
                if (hash == null) return@channelFlow
                launch {
                    // Anything else won't get better by asking again.
                    while ((marksRepository.refresh(hash) as? Outcome.Failure)?.error == AppError.Network) delay(RETRY_MS)
                }
                marksRepository.marks(hash).collect(::send)
            }
        }
        .whileShown(null)

    /** The marks of a track before each change made here. */
    private class History(val hash: String, val before: List<Marks>)

    private val history = MutableStateFlow(History("", emptyList()))
    val canUndo: StateFlow<Boolean> = combine(history, player.state) { history, state ->
        history.hash == state.current?.hash && history.before.isNotEmpty()
    }.whileShown(false)

    private val _snap = MutableStateFlow(true)
    /** New cues go to the nearest beat. */
    val snap: StateFlow<Boolean> = _snap.asStateFlow()

    val playlists: StateFlow<List<Playlist>> = repository.playlists().whileShown(emptyList())

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    fun onTogglePlaying() = player.togglePlaying()
    fun onNext() = player.next()
    fun onPrevious() = player.previous()
    fun onToggleShuffle() = player.toggleShuffle()
    fun onCycleRepeat() = player.cycleRepeat()

    /** [fraction] of the track, from 0 to 1. */
    fun onSeek(fraction: Float) {
        val duration = state.value.current?.durationMs ?: return
        player.seekTo((duration * fraction.toDouble()).toLong())
    }

    /** What is playing, to the playlist called [name]. */
    fun onAddTo(name: String) {
        val hash = state.value.current?.hash ?: return
        viewModelScope.launch {
            _message.value = when (val result = repository.createOrExtend(name, setOf(hash))) {
                is Outcome.Success -> UiMessage.AddedToPlaylist(1, name)
                is Outcome.Failure -> UiMessage.Failed(result.error)
            }
        }
    }

    fun onMessageShown() { _message.value = null }

    // ---- cue points and beat grid. Times are those of the marks.

    /** Where the needle is right now: under the finger, or where the player is. */
    fun markTime(): Double = drag?.timeMs ?: (player.positionMs + lag)

    private class Drag(val hash: String, val wasPlaying: Boolean, var timeMs: Double) {
        /** It has moved, and is heard. Until then it may be just a touch. */
        var moved = false
    }
    private var drag: Drag? = null

    /**
     * A finger takes the waveform to [timeMs], or lets go of it if null. Meanwhile what is
     * heard is what passes under the needle or, if not [exact], the music from there on;
     * afterwards it goes on, if it was playing.
     */
    fun onScrub(timeMs: Double?, exact: Boolean = true) {
        val now = state.value
        val current = now.current
        val drag = drag
        when {
            timeMs == null || current == null || (drag != null && drag.hash != current.hash) -> letGo()
            drag == null -> this.drag = Drag(current.hash, now.isPlaying || now.isLoading, timeMs)
            timeMs != drag.timeMs -> {
                drag.timeMs = timeMs
                if (drag.moved) {
                    scrubber.move(timeMs - lag)
                } else {
                    drag.moved = true
                    player.setPlaying(false)
                    scrubber.start(drag.hash, timeMs - lag, exact)
                }
            }
        }
    }

    /** The waveform that can be dragged is on screen, and the music moves on. */
    fun onWaveShown() { if (drag == null) state.value.current?.let { scrubber.prepare(it.hash, player.positionMs.toDouble()) } }

    /** Cues are being played, and not just music. */
    fun onWaveVisible(visible: Boolean) = player.quickStart(visible)

    private fun letGo() {
        val drag = drag ?: return
        this.drag = null
        if (!drag.moved) return
        scrubber.stop()
        if (drag.wasPlaying) player.setPlaying(true)
    }

    override fun onCleared() {
        letGo()
        scrubber.release()
    }

    private val lag: Double get() = marks.value?.playerLagMs ?: 0.0
    private val grid: Grid? get() = marks.value?.grid

    fun onSeekTo(timeMs: Double) = player.seekTo((timeMs - lag).roundToLong().coerceAtLeast(0))

    /** Forward, or back if negative. Half a second for each when there is no grid. */
    fun onJump(beats: Int) = onSeekTo(markTime() + beats * (grid?.beatMs ?: 500.0))

    fun onToggleSnap() { _snap.value = !_snap.value }

    /** Goes to the cue in [slot] or, if there is none, sets one here. */
    fun onCue(slot: Int) {
        val cue = marks.value?.marks?.cue(slot)
        if (cue != null) onSeekTo(cue.timeMs) else setCueHere { Cue(slot, 0.0) }
    }

    /** The one in [slot], to where the player is. */
    fun onMoveCueHere(slot: Int) = setCueHere { it.cue(slot) }

    private fun setCueHere(which: (Marks) -> Cue?) {
        val here = markTime().coerceAtLeast(0.0)
        val time = if (_snap.value) grid?.nearestBeatMs(here) ?: here else here
        edit { now -> which(now.marks)?.let { now.marks.with(it.copy(timeMs = time)) } ?: now.marks }
    }

    fun onChangeCue(slot: Int, color: Int, name: String) = edit { now ->
        now.marks.cue(slot)?.let { now.marks.with(it.copy(color = color, name = name.trim().take(Cue.MAX_NAME))) } ?: now.marks
    }

    fun onDeleteCue(slot: Int) = edit { it.marks.without(slot) }

    /** Some bar starts right here. */
    fun onDownbeatHere() {
        val here = markTime()
        editGrid { it.copy(downbeatMs = here) }
    }

    /** And another one here: between both, they say the tempo. */
    fun onDownbeatAlsoHere() {
        val here = markTime()
        editGrid { it.withDownbeatAlsoAt(here) }
    }

    fun onShiftGrid(ms: Double) = editGrid { it.copy(downbeatMs = it.downbeatMs + ms) }

    /** The beat the grid was placed on stays where it is. */
    fun onTempo(bpm: Double) = setTempo(bpm)

    fun onMultiplyTempo(by: Double) { grid?.let { setTempo(it.bpm * by) } }

    fun onResetGrid() = edit { it.marks.copy(grid = null) }

    private fun setTempo(bpm: Double, sameAsLast: Boolean = false) {
        // As many decimals as rekordbox keeps.
        val rounded = (bpm * 100).roundToLong() / 100.0
        if (rounded !in Grid.BPM_RANGE) return
        val here = markTime()
        edit(sameAsLast) { it.marks.copy(grid = it.grid?.copy(bpm = rounded) ?: Grid(rounded, here)) }
    }

    private var taps = emptyList<Long>()

    /** Once for each beat heard; from the fourth on, they say the tempo. */
    fun onTapTempo(atMs: Long = SystemClock.uptimeMillis()) {
        val goesOn = taps.isNotEmpty() && atMs - taps.last() < TAP_PAUSE_MS
        taps = if (goesOn) taps + atMs else listOf(atMs)
        if (taps.size >= MIN_TAPS) {
            setTempo(60_000.0 * (taps.size - 1) / (atMs - taps.first()), sameAsLast = taps.size > MIN_TAPS)
        }
    }

    fun onUndo() {
        val now = history.value
        val marks = now.before.lastOrNull() ?: return
        if (now.hash != state.value.current?.hash) return
        history.value = History(now.hash, now.before.dropLast(1))
        viewModelScope.launch {
            marksRepository.edit(now.hash) { marks }
            sender.send()
        }
    }

    private fun editGrid(change: (Grid) -> Grid) = edit { now -> now.marks.copy(grid = now.grid?.let(change)) }

    /** [sameAsLast]: part of the same gesture as the change before, to be undone with it. */
    private fun edit(sameAsLast: Boolean = false, change: (TrackMarks) -> Marks) {
        val hash = state.value.current?.hash ?: return
        if (marks.value == null) return
        viewModelScope.launch {
            var after: Marks? = null
            val before = marksRepository.edit(hash) { now -> change(now).also { after = it } }.marks
            if (after == before) return@launch
            val past = history.value.takeIf { it.hash == hash }?.before.orEmpty()
            if (!sameAsLast || past.isEmpty()) history.value = History(hash, (past + before).takeLast(MAX_UNDO))
            sender.send()
        }
    }

    private fun <T> Flow<T>.whileShown(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    private companion object {
        const val TICK_MS = 250L
        const val RETRY_MS = 10_000L
        const val MAX_UNDO = 100
        const val MIN_TAPS = 4
        const val TAP_PAUSE_MS = 2_000L
    }
}
