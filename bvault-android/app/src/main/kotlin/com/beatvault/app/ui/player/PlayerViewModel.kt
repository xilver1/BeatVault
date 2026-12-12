package com.beatvault.app.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Behind the mini player and the full one. Each thing is only worked out while a screen shows it. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: MusicPlayer,
    private val waveforms: Waveforms,
    private val repository: PlaylistRepository,
) : ViewModel() {
    val state: StateFlow<PlayerState> = player.state

    val positionMs: StateFlow<Long> = player.state
        .flatMapLatest { state ->
            flow {
                emit(state.positionMs)
                while (state.isPlaying) {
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

    private fun <T> Flow<T>.whileShown(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    private companion object {
        const val TICK_MS = 250L
    }
}
