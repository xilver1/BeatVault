package com.beatvault.app.ui.soulseek

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.map
import com.beatvault.core.soulseek.RecentSearch
import com.beatvault.core.soulseek.SearchMode
import com.beatvault.core.soulseek.Soulseek
import com.beatvault.core.soulseek.SoulseekSearch
import com.beatvault.core.youtube.DownloadSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class SoulseekUiState(
    val mode: SearchMode = SearchMode.Described,
    /** The search on screen. Null while there is none, or until it is known. */
    val search: SoulseekSearch? = null,
    /** A search was asked for or opened, and nothing is known of it yet. */
    val opening: Boolean = false,
    /** Why what is on screen could not be brought up to date. */
    val error: AppError? = null,
    val selection: Set<Int> = emptySet(),
    val submitting: Boolean = false,
    val recent: List<RecentSearch> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    /** Writing what to look for. */
    val isStart get() = search == null && !opening
}

@HiltViewModel
class SoulseekViewModel @Inject constructor(
    private val soulseek: Soulseek,
    private val playlists: PlaylistRepository,
    private val monitor: DownloadMonitor,
    private val saved: SavedStateHandle,
) : ViewModel() {

    // Apart from the rest of the state, as in the library: see LibraryViewModel.
    val prompt: StateFlow<String> = saved.getStateFlow(PROMPT, "")

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    /** Kept, so that what Android closes in the background opens where it was. */
    private var searchId: Long?
        get() = saved[SEARCH]
        set(value) { saved[SEARCH] = value }

    private val _state = MutableStateFlow(SoulseekUiState(opening = searchId != null))
    val state: StateFlow<SoulseekUiState> =
        combine(_state, playlists.playlists()) { state, playlists -> state.copy(playlists = playlists) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), _state.value)

    /** Cuts short the wait for the next look at the server. */
    private val lookNow = Channel<Unit>(Channel.CONFLATED)

    // ---- search

    fun onPromptChange(prompt: String) { saved[PROMPT] = prompt.take(MAX_PROMPT) }

    fun onModeChange(mode: SearchMode) = _state.update { it.copy(mode = mode) }

    fun onSearch() {
        val asked = prompt.value.trim()
        if (asked.isEmpty() || _state.value.submitting) return
        val mode = _state.value.mode
        show(null, opening = true)
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val started = soulseek.start(asked, mode)
            _state.update { it.copy(submitting = false) }
            // Unless the user went back meanwhile: it will be among the recent ones.
            if (_state.value.opening && searchId == null) {
                when (started) {
                    is Outcome.Success -> searchId = started.value
                    is Outcome.Failure -> {
                        _state.update { it.copy(opening = false) }
                        _message.value = UiMessage.Failed(started.error)
                    }
                }
            }
            lookNow.trySend(Unit)
        }
    }

    fun onOpen(recent: RecentSearch) {
        saved[PROMPT] = recent.prompt
        show(recent.id, opening = true)
        lookNow.trySend(Unit)
    }

    /** Back to writing. The search goes on by itself. */
    fun onLeave() {
        show(null, opening = false)
        lookNow.trySend(Unit)
    }

    /** The model can't help: the user puts the words. */
    fun onUseWords() {
        onLeave()
        onModeChange(SearchMode.Words)
    }

    private fun show(id: Long?, opening: Boolean) {
        searchId = id
        _state.update { it.copy(search = null, opening = opening, error = null, selection = emptySet()) }
    }

    // ---- download

    fun onToggle(trackId: Int) = _state.update {
        val track = it.search?.tracks?.find { track -> track.id == trackId }
        when {
            trackId in it.selection -> it.copy(selection = it.selection - trackId)
            track?.canBeChosen == true -> it.copy(selection = it.selection + trackId)
            else -> it
        }
    }

    /** Downloads the selection, into [playlist] if there is one. */
    fun onDownload(playlist: Playlist?) = submit { Outcome.Success(listOfNotNull(playlist?.id)) }

    fun onDownloadToNew(playlistName: String) = submit { playlists.createOrExtend(playlistName).map { listOf(it) } }

    private fun submit(playlistIds: suspend () -> Outcome<List<String>>) {
        val search = _state.value.search ?: return
        val chosen = _state.value.selection
        if (chosen.isEmpty() || _state.value.submitting) return
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val result = when (val ids = playlistIds()) {
                is Outcome.Success -> soulseek.download(search.id, chosen, ids.value)
                is Outcome.Failure -> ids
            }
            _state.update { it.copy(submitting = false) }
            when (result) {
                // Everything stays selected, to try again.
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    monitor.look()
                    _message.value = UiMessage.DownloadsStarted(DownloadSummary(result.value))
                    if (searchId == search.id) _state.update { it.copy(selection = it.selection - chosen) }
                }
            }
            lookNow.trySend(Unit)
        }
    }

    // ---- follow

    /** Keeps what is on screen up to date until cancelled, which is when it goes out of sight. */
    suspend fun follow() {
        playlists.refresh()
        while (true) {
            val wait = searchId?.let { lookAt(it) } ?: lookAtRecent()
            if (wait == NEVER) lookNow.receive() else withTimeoutOrNull(wait) { lookNow.receive() }
        }
    }

    /** Both say when to look again. */
    private suspend fun lookAtRecent(): Duration {
        val recent = soulseek.recent()
        if (searchId != null) return Duration.ZERO
        _state.update {
            when (recent) {
                is Outcome.Success -> it.copy(recent = recent.value, error = null)
                is Outcome.Failure -> it.copy(error = recent.error)
            }
        }
        return if (recent is Outcome.Failure && recent.error != AppError.NotSetUp) RETRY_EVERY else NEVER
    }

    private suspend fun lookAt(id: Long): Duration {
        val result = soulseek.search(id)
        // By now the user may be looking at something else.
        if (id != searchId) return Duration.ZERO
        return when (result) {
            is Outcome.Failure -> {
                _state.update { it.copy(error = result.error) }
                RETRY_EVERY
            }
            is Outcome.Success -> {
                val search = result.value
                // A search opened again is repeated as it was made.
                _state.update { it.copy(mode = if (it.opening) search.mode else it.mode, search = search, opening = false, error = null) }
                when {
                    search.running -> LOOK_EVERY
                    search.tracks.any { it.download?.isActive == true } -> DOWNLOADS_EVERY
                    else -> NEVER
                }
            }
        }
    }

    fun onRetry() {
        lookNow.trySend(Unit)
    }

    fun onMessageShown() { _message.value = null }

    internal companion object {
        const val PROMPT = "prompt"
        const val SEARCH = "search"

        /** The server takes no more. */
        const val MAX_PROMPT = 500
        val LOOK_EVERY = 1.seconds
        val DOWNLOADS_EVERY = 3.seconds
        val RETRY_EVERY = 5.seconds

        /** Nothing will change unless it is asked for. */
        private val NEVER = Duration.INFINITE
    }
}
