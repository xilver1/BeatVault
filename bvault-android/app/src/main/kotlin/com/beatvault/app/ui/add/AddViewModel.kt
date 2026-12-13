package com.beatvault.app.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.map
import com.beatvault.core.upload.FileUpload
import com.beatvault.core.upload.Uploads
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.YouTubeLink
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.findYouTubeLink
import com.beatvault.core.youtube.watchUrl
import com.beatvault.core.youtube.withoutLinks
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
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

sealed interface SearchState {
    /** Nothing has been searched for. */
    data object None : SearchState
    data object Running : SearchState
    data class Found(
        val videos: List<Video>,
        /** Title of the YouTube playlist they come from, if that is what was opened. */
        val playlist: String? = null,
    ) : SearchState
    data class Failed(val error: AppError) : SearchState
}

data class AddUiState(
    val search: SearchState = SearchState.None,
    /** Ids of the found videos to download. */
    val selection: Set<String> = emptySet(),
    val submitting: Boolean = false,
    /** Null until the server answers for the first time. */
    val downloads: List<Download>? = null,
    /** Why [downloads] could not be brought up to date. */
    val downloadsError: AppError? = null,
    /** The user pulled to refresh. */
    val refreshing: Boolean = false,
    /** Ids of every video downloaded in the past, including those no longer in [downloads]. */
    val downloadedBefore: Set<String> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    /** Files on their way from the phone. */
    val uploads: List<FileUpload> = emptyList(),
    /** Adding from YouTube. Otherwise, the sources and the downloads are on screen. */
    val youTubeOpen: Boolean = false,
) {
    fun statusOf(videoId: String): VideoStatus {
        // Only the latest attempt counts, and the list has one entry per URL.
        val stage = downloads?.find { it.videoId == videoId }?.stage
        return when {
            stage == DownloadStage.Queued || stage == DownloadStage.Downloading -> VideoStatus.Downloading
            videoId in downloadedBefore || stage != null && stage != DownloadStage.Failed -> VideoStatus.Owned
            else -> VideoStatus.New
        }
    }
}

@HiltViewModel
class AddViewModel @Inject constructor(
    private val youTube: YouTubeRepository,
    private val downloads: Downloads,
    private val uploads: Uploads,
    private val playlists: PlaylistRepository,
) : ViewModel() {

    // Apart from the rest of the state, as in the library: see LibraryViewModel.
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val _state = MutableStateFlow(AddUiState())
    val state: StateFlow<AddUiState> =
        combine(_state, playlists.playlists(), uploads.uploads) { state, playlists, uploads -> state.copy(playlists = playlists, uploads = uploads) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AddUiState())

    private var searching: Job? = null

    /** Cuts short the wait for the next look at the downloads. */
    private val lookNow = Channel<Unit>(Channel.CONFLATED)

    // ---- sources

    fun onOpenYouTube() = _state.update { it.copy(youTubeOpen = true) }

    fun onCloseYouTube() {
        onLeaveSearch()
        _state.update { it.copy(youTubeOpen = false) }
    }

    /** Files from the phone or Drive, for the playlist with that name if there is one. */
    fun onFilesChosen(uris: List<String>, playlist: String?) = uploads.start(uris, playlist)

    fun onClearUploads() = uploads.clearEnded()

    // ---- search

    fun onQueryChange(query: String) {
        _query.value = query
        if (query.isEmpty()) leaveSearch()
    }

    /** Searches for the text, or goes straight to the video if it is a link. */
    fun onSearch() {
        val text = _query.value.trim()
        if (text.isEmpty()) return
        leaveSearch()
        when (val link = findYouTubeLink(text)) {
            null -> {
                _state.update { it.copy(search = SearchState.Running) }
                searching = viewModelScope.launch {
                    launch { markDownloadedBefore() }
                    val search = when (val result = youTube.search(text)) {
                        is Outcome.Success -> SearchState.Found(result.value)
                        is Outcome.Failure -> SearchState.Failed(result.error)
                    }
                    _state.update { it.copy(search = search) }
                }
            }
            is YouTubeLink.Video -> {
                // Ready to download at once; its title can arrive later, or not at all.
                _state.update { it.copy(search = SearchState.Found(listOf(Video(link.id)))).choosing(setOf(link.id)) }
                searching = viewModelScope.launch {
                    launch { markDownloadedBefore() }
                    val described = youTube.describe(link.id)
                    if (described is Outcome.Success) {
                        _state.update { it.copy(search = SearchState.Found(listOf(described.value))) }
                    }
                }
            }
            is YouTubeLink.Playlist -> {
                _state.update { it.copy(search = SearchState.Running) }
                searching = viewModelScope.launch {
                    // First, so that all there is to download can be chosen at once.
                    val marking = launch { markDownloadedBefore() }
                    val result = youTube.playlist(link.url)
                    marking.join()
                    _state.update {
                        when (result) {
                            is Outcome.Success -> it.copy(search = SearchState.Found(result.value.videos, result.value.title))
                                .choosing(result.value.videos.mapTo(HashSet()) { video -> video.id })
                            is Outcome.Failure -> it.copy(search = SearchState.Failed(result.error))
                        }
                    }
                }
            }
        }
    }

    fun onLeaveSearch() = onQueryChange("")

    /** Text from another app: a YouTube link to download, or something to search for. */
    fun onShared(text: String) {
        onOpenYouTube()
        when (val link = findYouTubeLink(text)) {
            null -> {
                // Not searched yet: it's likely to need editing.
                leaveSearch()
                _query.value = withoutLinks(text)
            }
            else -> {
                _query.value = if (link is YouTubeLink.Video) watchUrl(link.id) else text
                onSearch()
            }
        }
    }

    private fun leaveSearch() {
        searching?.cancel()
        _state.update { it.copy(search = SearchState.None, selection = emptySet()) }
    }

    /** Without this the results still work, so a failure is not worth a message. */
    private suspend fun markDownloadedBefore() {
        val ids = youTube.downloadedVideoIds()
        if (ids is Outcome.Success) _state.update { it.copy(downloadedBefore = ids.value).choosing(it.selection) }
    }

    /** Selects [ids], except the ones there is no need to download. */
    private fun AddUiState.choosing(ids: Set<String>) =
        copy(selection = ids.filterTo(HashSet()) { statusOf(it) == VideoStatus.New })

    fun onToggle(videoId: String) = _state.update {
        if (videoId in it.selection) it.copy(selection = it.selection - videoId) else it.choosing(it.selection + videoId)
    }

    /** Selects everything there is to download, or nothing if it already is. */
    fun onToggleAll() = _state.update {
        val videos = (it.search as? SearchState.Found)?.videos.orEmpty()
        val all = it.choosing(videos.mapTo(HashSet()) { video -> video.id })
        if (all.selection == it.selection) it.copy(selection = emptySet()) else all
    }

    // ---- download

    /** Downloads the selection, into [playlist] if there is one. */
    fun onDownload(playlist: Playlist?) = submit { Outcome.Success(listOfNotNull(playlist?.id)) }

    fun onDownloadToNew(playlistName: String) = submit { playlists.createOrExtend(playlistName).map { listOf(it) } }

    private fun submit(playlistIds: suspend () -> Outcome<List<String>>) {
        val search = _state.value.search as? SearchState.Found ?: return
        val chosen = search.videos.filter { it.id in _state.value.selection }
        if (chosen.isEmpty() || _state.value.submitting) return
        // A playlist is wanted whole: what is already here goes along, only to be filed with the rest.
        val owned = if (search.playlist == null) emptyList() else search.videos.filter { _state.value.statusOf(it.id) == VideoStatus.Owned }
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val result = when (val ids = playlistIds()) {
                is Outcome.Success -> {
                    val wanted = if (ids.value.isEmpty()) chosen else search.videos.filter { it in chosen || it in owned }
                    youTube.download(wanted, ids.value)
                }
                is Outcome.Failure -> ids
            }
            _state.update { it.copy(submitting = false) }
            lookNow.trySend(Unit)
            when (result) {
                // Everything stays selected, to try again.
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    _message.value = UiMessage.DownloadsStarted(result.value)
                    _state.update { it.copy(selection = it.selection - chosen.mapTo(HashSet()) { video -> video.id }) }
                    // Unless the user is already on to something else.
                    if (_state.value.search is SearchState.Found && _state.value.selection.isEmpty()) onCloseYouTube()
                }
            }
        }
    }

    fun onRetry(download: Download) {
        viewModelScope.launch {
            val result = downloads.retry(download.jobId)
            if (result is Outcome.Failure) _message.value = UiMessage.Failed(result.error)
            lookNow.trySend(Unit)
        }
    }

    // ---- follow

    /**
     * Keeps the downloads up to date until cancelled, which is when the screen
     * goes out of sight. Once M10 brings the WebSocket, its events replace the wait.
     */
    suspend fun followDownloads() {
        playlists.refresh()
        while (true) {
            val result = downloads.recent()
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(downloads = result.value, downloadsError = null, refreshing = false)
                    is Outcome.Failure -> it.copy(downloadsError = result.error, refreshing = false)
                }
            }
            val wait = when {
                result is Outcome.Failure -> RETRY_EVERY
                _state.value.downloads.orEmpty().any { it.stage.isActive } -> POLL_EVERY
                else -> null // nothing will change unless it is asked for
            }
            if (wait == null) lookNow.receive() else withTimeoutOrNull(wait) { lookNow.receive() }
        }
    }

    fun onRefresh() {
        _state.update { it.copy(refreshing = true) }
        lookNow.trySend(Unit)
    }

    fun onMessageShown() { _message.value = null }

    internal companion object {
        val POLL_EVERY = 3.seconds
        val RETRY_EVERY = 10.seconds
    }
}
