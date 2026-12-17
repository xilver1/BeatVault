package com.beatvault.app.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.SpotifyImports
import com.beatvault.core.youtube.DownloadSummary
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.upload.FileUpload
import com.beatvault.core.upload.Uploads
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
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

data class DownloadsUiState(
    /** Null until the server answers for the first time. */
    val downloads: List<Download>? = null,
    /** Why [downloads] could not be brought up to date. */
    val error: AppError? = null,
    /** The user pulled to refresh. */
    val refreshing: Boolean = false,
    val order: DownloadOrder = DownloadOrder.Day,
    /** Files on their way from the phone. */
    val uploads: List<FileUpload> = emptyList(),
    /** The groups the user has opened or closed, in each order. */
    val chosen: Map<Pair<DownloadOrder, DownloadGroup>, Boolean> = emptyMap(),
    val tab: DownloadsTab = DownloadsTab.All,
) {
    /** Soulseek files nobody has sent yet. */
    val waiting: List<Download> get() = downloads.orEmpty().filter { it.stage == DownloadStage.Waiting }

    /** By source there are few headings with a lot under each: closed, they can all be seen at once. */
    fun isOpen(group: DownloadGroup, groups: Int): Boolean =
        group == DownloadGroup.All || chosen[order to group] ?: (order != DownloadOrder.Source || groups == 1)
}

enum class DownloadsTab { All, Waiting }

/** Another screen to go to for a download. */
sealed interface Elsewhere {
    data class Import(val id: String, val position: Int) : Elsewhere
    data class Soulseek(val prompt: String) : Elsewhere
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val downloads: Downloads,
    private val uploads: Uploads,
    private val monitor: DownloadMonitor,
    private val imports: SpotifyImports,
) : ViewModel() {

    private val _elsewhere = MutableStateFlow<Elsewhere?>(null)
    val elsewhere: StateFlow<Elsewhere?> = _elsewhere.asStateFlow()

    fun onElsewhereOpened() { _elsewhere.value = null }

    fun onTabChange(tab: DownloadsTab) = _state.update { it.copy(tab = tab) }

    fun onCancel(download: Download) {
        viewModelScope.launch {
            val result = downloads.cancel(download.jobId)
            if (result is Outcome.Failure) _message.value = UiMessage.Failed(result.error)
            lookNow.trySend(Unit)
        }
    }

    /**
     * Gets from YouTube a track that waits for a Soulseek user, with the video its
     * import heard to be the recording; with none, the import opens at the track.
     */
    fun onFromYouTube(download: Download) {
        val chosenIn = download.chosenIn ?: return
        viewModelScope.launch {
            val import = imports.get(chosenIn.id)
            val video = (import as? Outcome.Success)?.value?.tracks
                ?.find { it.position == chosenIn.position }?.youTube?.videoId
            if (import is Outcome.Failure) {
                _message.value = UiMessage.Failed(import.error)
                return@launch
            }
            if (video == null) {
                _elsewhere.value = Elsewhere.Import(chosenIn.id, chosenIn.position)
                return@launch
            }
            when (val planned = imports.plan(chosenIn.id, null, listOf(Choice.YouTube(chosenIn.position, video)))) {
                is Outcome.Failure -> _message.value = UiMessage.Failed(planned.error)
                is Outcome.Success -> {
                    monitor.look()
                    _message.value = UiMessage.DownloadsStarted(DownloadSummary(planned.value.queued))
                }
            }
            lookNow.trySend(Unit)
        }
    }

    fun onFindAnother(download: Download) {
        val chosenIn = download.chosenIn
        _elsewhere.value = if (chosenIn != null) {
            Elsewhere.Import(chosenIn.id, chosenIn.position)
        } else {
            Elsewhere.Soulseek(download.title.orEmpty())
        }
    }

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val _state = MutableStateFlow(DownloadsUiState())
    val state: StateFlow<DownloadsUiState> = combine(_state, uploads.uploads) { state, uploads -> state.copy(uploads = uploads) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    /** Cuts short the wait for the next look at the downloads. */
    private val lookNow = Channel<Unit>(Channel.CONFLATED)

    fun onOrderChange(order: DownloadOrder) = _state.update { it.copy(order = order) }

    fun onOpenGroup(group: DownloadGroup, open: Boolean) = _state.update { it.copy(chosen = it.chosen + ((it.order to group) to open)) }

    fun onClearUploads() = uploads.clearEnded()

    fun onRetry(download: Download) {
        viewModelScope.launch {
            val result = downloads.retry(download.jobId)
            if (result is Outcome.Failure) _message.value = UiMessage.Failed(result.error) else monitor.look()
            lookNow.trySend(Unit)
        }
    }

    fun onRefresh() {
        _state.update { it.copy(refreshing = true) }
        lookNow.trySend(Unit)
    }

    /**
     * Keeps the downloads up to date until cancelled, which is when the screen
     * goes out of sight. Once M10 brings the WebSocket, its events replace the wait.
     */
    suspend fun follow() {
        // The whole history is only read to begin with, when asked for and once all
        // have ended. Meanwhile the recent ones, which include those on their way, will do.
        var whole = true
        while (true) {
            val result = downloads.recent(if (whole) Downloads.ALL else Downloads.RECENT)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(
                        downloads = if (whole) result.value else result.value.over(it.downloads.orEmpty()),
                        error = null,
                        refreshing = false,
                    )
                    is Outcome.Failure -> it.copy(error = result.error, refreshing = false)
                }
            }
            // Asked for from somewhere else: the rest of the app doesn't know yet.
            val active = (result as? Outcome.Success)?.value.orEmpty().any { it.stage.isActive }
            if (active && monitor.now?.isActive != true) monitor.look()
            when {
                result is Outcome.Failure -> withTimeoutOrNull(RETRY_EVERY) { lookNow.receive() }
                active ->
                    whole = withTimeoutOrNull(POLL_EVERY) { lookNow.receive() } != null
                // Nothing will change unless it is asked for.
                whole -> lookNow.receive()
                else -> whole = true
            }
        }
    }

    /** These, and those of [before] that they leave out. */
    private fun List<Download>.over(before: List<Download>): List<Download> {
        val known = mapTo(HashSet()) { it.jobId }
        return this + before.filter { it.jobId !in known }
    }

    fun onMessageShown() { _message.value = null }

    internal companion object {
        val POLL_EVERY = 3.seconds
        val RETRY_EVERY = 10.seconds
    }
}
