package com.beatvault.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.ui.common.SyncState
import com.beatvault.app.ui.common.Syncer
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.library.LibraryRepository
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.library.Track
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.library.TrackSort
import com.beatvault.core.network.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    /** Null while the cache is being read for the first time. */
    val tracks: List<Track>? = null,
    /** The filter that produced [tracks]; a moment behind the one being edited. */
    val appliedFilter: TrackFilter = TrackFilter(),
    val playlists: List<Playlist> = emptyList(),
    /** Hashes. Survives searching, so a selection can be built over several searches. */
    val selection: Set<String> = emptySet(),
    /** Hash of the track in the player. */
    val playing: String? = null,
    val sync: SyncState = SyncState(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val player: MusicPlayer,
) : ViewModel() {

    private val syncer = Syncer(viewModelScope) {
        // The playlists too: tracks can be added to them from here, possibly
        // before the playlists tab was ever opened.
        val lists = playlists.refresh()
        val tracks = library.refresh()
        if (tracks is Outcome.Failure) tracks else lists
    }
    private val selection = MutableStateFlow(emptySet<String>())

    // Apart from the rest of the state: the search field must see each keystroke
    // at once, not after the query it triggers.
    private val _filter = MutableStateFlow(TrackFilter())
    val filter: StateFlow<TrackFilter> = _filter.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    val state: StateFlow<LibraryUiState> = combine(
        _filter.flatMapLatest { filter -> library.tracks(filter).map { it to filter } },
        playlists.playlists(),
        selection,
        player.state.map { it.current?.hash }.distinctUntilChanged(),
        syncer.state,
    ) { (tracks, filter), playlists, selection, playing, sync ->
        LibraryUiState(tracks, filter, playlists, selection, playing, sync)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun onVisible() = syncer.sync()
    fun onRefresh() = syncer.sync(byUser = true)

    fun onQueryChange(query: String) = _filter.update { it.copy(query = query) }
    fun onSortChange(sort: TrackSort) = _filter.update { it.copy(sort = sort) }
    fun onOnlyUnanalyzedChange(only: Boolean) = _filter.update { it.copy(onlyUnanalyzed = only) }

    /** Plays it, and then the rest of the list as it is on screen. */
    fun onPlay(hash: String) {
        val tracks = state.value.tracks ?: return
        val start = tracks.indexOfFirst { it.hash == hash }
        if (start >= 0) player.play(tracks, start)
    }

    fun onToggle(hash: String) = selection.update { if (hash in it) it - hash else it + hash }
    fun onClearSelection() { selection.value = emptySet() }

    /** Adds the selection to the playlist called [name], which is created if it doesn't exist. */
    fun onAddSelectionTo(name: String) {
        val hashes = selection.value
        if (hashes.isEmpty()) return
        viewModelScope.launch {
            when (val result = playlists.createOrExtend(name, hashes)) {
                is Outcome.Success -> {
                    // Only what was sent: more may have been selected meanwhile.
                    selection.update { it - hashes }
                    _message.value = UiMessage.AddedToPlaylist(hashes.size, name)
                }
                // The selection stays, so it can be retried.
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
            }
        }
    }

    fun onMessageShown() { _message.value = null }
}
