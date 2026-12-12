package com.beatvault.app.ui.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.SyncState
import com.beatvault.app.ui.common.Syncer
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.network.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistsUiState(
    /** Null while the cache is being read for the first time. */
    val playlists: List<Playlist>? = null,
    val sync: SyncState = SyncState(),
)

@HiltViewModel
class PlaylistsViewModel @Inject constructor(private val repository: PlaylistRepository) : ViewModel() {

    private val syncer = Syncer(viewModelScope) { repository.refresh() }

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    val state: StateFlow<PlaylistsUiState> =
        combine(repository.playlists(), syncer.state, ::PlaylistsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistsUiState())

    fun onVisible() = syncer.sync()
    fun onRefresh() = syncer.sync(byUser = true)

    fun onCreate(name: String) {
        viewModelScope.launch {
            val result = repository.createOrExtend(name)
            if (result is Outcome.Failure) _message.value = UiMessage.Failed(result.error)
        }
    }

    fun onMessageShown() { _message.value = null }
}
