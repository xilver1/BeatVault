package com.beatvault.app.ui.youtube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.SharedText
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.google.GoogleAccount
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.YouTubeAccount
import com.beatvault.core.youtube.YouTubePlaylist
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.cookiesOfFile
import com.beatvault.core.youtube.findPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface YouTubeUiState {
    data object Loading : YouTubeUiState
    data class Failed(val error: AppError) : YouTubeUiState

    /** [expired]: there was permission, and Google has ended it since. */
    data class Disconnected(val expired: Boolean) : YouTubeUiState

    /** Google's page is open in the browser, waiting for the user. */
    data object Asking : YouTubeUiState
    data class Connected(val playlists: List<YouTubePlaylist>) : YouTubeUiState
}

@HiltViewModel
class YouTubeViewModel @Inject constructor(
    private val google: GoogleAccount,
    private val youTube: YouTubeRepository,
    private val session: YouTubeAccount,
    private val shared: SharedText,
    private val app: AppFront,
) : ViewModel() {
    private val _state = MutableStateFlow<YouTubeUiState>(YouTubeUiState.Loading)
    val state: StateFlow<YouTubeUiState> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    /** Address to open in a browser. */
    private val _page = MutableStateFlow<String?>(null)
    val page: StateFlow<String?> = _page.asStateFlow()

    /** Whether the server holds a session of the user's, for its downloads. */
    private val _lent = MutableStateFlow(false)
    val lent: StateFlow<Boolean> = _lent.asStateFlow()

    private var working: Job? = null
    private var lastPage: String? = null

    init {
        load()
        viewModelScope.launch {
            val status = session.status()
            _lent.value = status is Outcome.Success && status.value != YouTubeAccount.Status.Missing
        }
    }

    /** Also what calls off asking for permission. */
    fun load() = work { _state.value = read() }

    private fun work(action: suspend () -> Unit) {
        working?.cancel()
        _page.value = null
        _state.value = YouTubeUiState.Loading
        working = viewModelScope.launch { action() }
    }

    private suspend fun read(): YouTubeUiState {
        if (!google.isConnected()) return YouTubeUiState.Disconnected(expired = false)
        return when (val playlists = youTube.myPlaylists()) {
            is Outcome.Success -> YouTubeUiState.Connected(playlists.value)
            is Outcome.Failure ->
                if (playlists.error == AppError.YouTubeSignIn) {
                    YouTubeUiState.Disconnected(expired = true)
                } else {
                    YouTubeUiState.Failed(playlists.error)
                }
        }
    }

    // ---- permission

    fun onConnect() = work {
        val result = google.connect(
            open = {
                lastPage = it
                _page.value = it
                _state.value = YouTubeUiState.Asking
            },
            comeBack = {
                _page.value = null
                _state.value = YouTubeUiState.Loading
                app.show()
            },
        )
        if (result is Outcome.Failure) _message.value = UiMessage.Failed(result.error)
        _state.value = read()
        if (result is Outcome.Success && _state.value is YouTubeUiState.Connected) _message.value = UiMessage.YouTubeConnected
    }

    fun onPageOpened(opened: Boolean) {
        _page.value = null
        if (opened) return
        _message.value = UiMessage.NoBrowser
        load()
    }

    /** The user closed the browser, and wants it back. */
    fun onOpenPageAgain() { _page.value = lastPage }

    fun onDisconnect() = work {
        google.disconnect()
        _state.value = read()
    }

    // ---- playlists

    /** Opens it in the Add screen, like a link shared from another app. */
    fun onOpenPlaylist(playlist: YouTubePlaylist) = shared.offer(playlist.url)

    /** Anybody's playlist. False if [text] has no YouTube link. */
    fun onOpenLink(text: String): Boolean {
        shared.offer(findPlaylist(text) ?: return false)
        return true
    }

    // ---- the session lent to the server

    /** Null if the file couldn't be read. */
    fun onCookiesFile(text: String?) {
        val cookies = text?.let(::cookiesOfFile)
        if (cookies == null) {
            _message.value = UiMessage.NotYouTubeCookies
        } else {
            lend(lent = true, UiMessage.YouTubeSessionLent) { session.connect(cookies) }
        }
    }

    fun onTakeBack() = lend(lent = false, null) { session.disconnect() }

    private fun lend(lent: Boolean, done: UiMessage?, action: suspend () -> Outcome<Unit>) {
        viewModelScope.launch {
            when (val result = action()) {
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    _lent.value = lent
                    _message.value = done
                }
            }
        }
    }

    fun onMessageShown() { _message.value = null }
}
