package com.beatvault.app.ui.youtube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.SharedText
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.YouTubeAccount
import com.beatvault.core.youtube.YouTubePlaylist
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.cookiesOfBrowser
import com.beatvault.core.youtube.cookiesOfFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

sealed interface YouTubeUiState {
    data object Loading : YouTubeUiState
    data class Failed(val error: AppError) : YouTubeUiState

    /** [expired]: it was connected, and YouTube has ended the session since. */
    data class Disconnected(val expired: Boolean) : YouTubeUiState
    data class Connected(val playlists: List<YouTubePlaylist>) : YouTubeUiState
}

@HiltViewModel
class YouTubeViewModel @Inject constructor(
    private val account: YouTubeAccount,
    private val youTube: YouTubeRepository,
    private val shared: SharedText,
) : ViewModel() {
    private val _state = MutableStateFlow<YouTubeUiState>(YouTubeUiState.Loading)
    val state: StateFlow<YouTubeUiState> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private var loading: Job? = null

    init {
        load()
    }

    fun load() {
        loading?.cancel()
        _state.value = YouTubeUiState.Loading
        loading = viewModelScope.launch { _state.value = read() }
    }

    private suspend fun read(): YouTubeUiState {
        when (val status = account.status()) {
            is Outcome.Failure -> return YouTubeUiState.Failed(status.error)
            is Outcome.Success -> if (status.value == YouTubeAccount.Status.Missing) return YouTubeUiState.Disconnected(expired = false)
        }
        // Even if it was taken for expired: asking is what settles it.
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

    /** Opens it in the Add screen, like a link shared from another app. */
    fun onOpenPlaylist(playlist: YouTubePlaylist) = shared.offer(playlist.url)

    /**
     * Looks at what the sign-in page has left in the browser. True once there is an
     * account in it, which is then handed over: the browser must forget it, or both
     * would go on with the same session and YouTube would end it.
     */
    fun onBrowserCookies(header: String?, clock: Clock = Clock.systemUTC()): Boolean {
        val cookies = cookiesOfBrowser(header, clock.instant().epochSecond) ?: return false
        connect(cookies)
        return true
    }

    /** Null if the file couldn't be read. */
    fun onCookiesFile(text: String?) {
        val cookies = text?.let(::cookiesOfFile)
        if (cookies == null) _message.value = UiMessage.NotYouTubeCookies else connect(cookies)
    }

    private fun connect(cookies: String) = change(UiMessage.YouTubeConnected) { account.connect(cookies) }

    fun onDisconnect() = change(null) { account.disconnect() }

    private fun change(done: UiMessage?, action: suspend () -> Outcome<Unit>) {
        loading?.cancel()
        val before = _state.value
        _state.value = YouTubeUiState.Loading
        loading = viewModelScope.launch {
            when (val result = action()) {
                is Outcome.Failure -> {
                    _message.value = UiMessage.Failed(result.error)
                    _state.value = before
                }
                is Outcome.Success -> {
                    _state.value = read()
                    if (_state.value is YouTubeUiState.Connected) _message.value = done
                }
            }
        }
    }

    fun onMessageShown() { _message.value = null }
}
