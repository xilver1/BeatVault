package com.beatvault.app.ui.playlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.ui.common.SyncState
import com.beatvault.app.ui.common.Syncer
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.files.ExportFilesController
import com.beatvault.app.ui.files.ExportFilesState
import com.beatvault.app.ui.files.FileExport
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.library.Track
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistDetailUiState(
    val loaded: Boolean = false,
    /** Null once [loaded] means the playlist is gone, deleted here or elsewhere. */
    val playlist: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val selection: Set<String> = emptySet(),
    /** Names of the user's other playlists, which this one can't take. */
    val otherNames: List<String> = emptyList(),
    /** Hash of the track in the player. */
    val playing: String? = null,
    val sync: SyncState = SyncState(),
) {
    val totalSecs: Double get() = tracks.sumOf { it.durationSecs ?: 0.0 }

    /** These would be left out of a USB export. */
    val unanalyzedCount: Int get() = tracks.count { it.status != AnalysisStatus.Analyzed }
}

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: PlaylistRepository,
    private val player: MusicPlayer,
    export: FileExport,
) : ViewModel() {

    private val id: String = checkNotNull(savedState["id"])
    private val selection = MutableStateFlow(emptySet<String>())

    private val syncer = Syncer(viewModelScope) {
        val result = repository.refreshTracks(id)
        // Deleted elsewhere: re-reading the list drops it here too, which closes the screen.
        if (result == Outcome.Failure(AppError.NotFound)) repository.refresh() else result
    }

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    val state: StateFlow<PlaylistDetailUiState> = combine(
        repository.playlist(id),
        repository.tracks(id),
        repository.playlists().map { all -> all.filter { it.id != id }.map { it.name } },
        selection,
        syncer.state,
    ) { playlist, tracks, otherNames, selection, sync ->
        PlaylistDetailUiState(
            loaded = true,
            playlist = playlist,
            tracks = tracks,
            // A refresh may have taken selected tracks away.
            selection = selection.intersect(tracks.mapTo(HashSet()) { it.hash }),
            otherNames = otherNames,
            sync = sync,
        )
    }.combine(player.state.map { it.current?.hash }.distinctUntilChanged()) { state, playing ->
        state.copy(playing = playing)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistDetailUiState())

    fun onVisible() = syncer.sync()
    fun onRefresh() = syncer.sync(byUser = true)

    /** Plays it, and then the rest of the playlist. */
    fun onPlay(hash: String) {
        val tracks = state.value.tracks
        val start = tracks.indexOfFirst { it.hash == hash }
        if (start >= 0) player.play(tracks, start)
    }

    fun onToggle(hash: String) = selection.update { if (hash in it) it - hash else it + hash }
    fun onClearSelection() { selection.value = emptySet() }

    fun onRename(name: String) = change { repository.rename(id, name) }

    /** On success the playlist leaves the cache and [state] says it is gone. */
    fun onDelete() = change { repository.delete(id) }

    fun onRemoveSelection() {
        val hashes = state.value.selection
        if (hashes.isEmpty()) return
        change {
            repository.removeTracks(id, hashes).also {
                if (it is Outcome.Success) {
                    selection.update { current -> current - hashes }
                    _message.value = UiMessage.RemovedFromPlaylist(hashes.size)
                }
            }
        }
    }

    fun onMessageShown() { _message.value = null }

    // A playlist's files go in a folder with its name.
    private val files = ExportFilesController(viewModelScope, export, subfolder = { state.value.playlist?.name }) { _message.value = it }

    /** Sharing or saving the tracks' own files: the selected ones, or else all. */
    val exportFiles: StateFlow<ExportFilesState> = files.state

    fun onShareFiles() = files.share(chosen())

    fun onShared() {
        files.onShared()
        selection.value = emptySet()
    }

    fun onCancelShare() = files.cancelShare()

    fun onSaveFiles(picked: String) {
        val tracks = chosen()
        files.save(tracks, picked)
        selection.update { it - tracks.mapTo(HashSet()) { t -> t.hash } }
    }

    /** The selected tracks, or, with none selected, the whole playlist. */
    private fun chosen(): List<Track> {
        val state = state.value
        return if (state.selection.isEmpty()) state.tracks else state.tracks.filter { it.hash in state.selection }
    }

    private fun change(action: suspend () -> Outcome<Unit>) {
        viewModelScope.launch {
            val error = (action() as? Outcome.Failure)?.error ?: return@launch
            _message.value = if (error is AppError.Conflict) UiMessage.PlaylistNameTaken else UiMessage.Failed(error)
        }
    }
}
