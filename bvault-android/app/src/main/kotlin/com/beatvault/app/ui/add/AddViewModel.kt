package com.beatvault.app.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.map
import com.beatvault.core.soundcloud.findSoundCloudLink
import com.beatvault.core.upload.Uploads
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.YouTubeLink
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.findSpotifyPlaylist
import com.beatvault.core.youtube.findYouTubeLink
import com.beatvault.core.youtube.watchUrl
import com.beatvault.core.youtube.withoutLinks
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    /** The latest, to tell which videos are on their way. */
    val downloads: List<Download> = emptyList(),
    /** Ids of every video downloaded in the past, including those no longer in [downloads]. */
    val downloadedBefore: Set<String> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    /** Adding from YouTube. Otherwise, the sources are on screen. */
    val youTubeOpen: Boolean = false,
) {
    fun statusOf(videoId: String): VideoStatus {
        // Only the latest attempt counts, and the list has one entry per URL.
        val stage = downloads.find { it.videoId == videoId }?.stage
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
    private val monitor: DownloadMonitor,
) : ViewModel() {

    // Apart from the rest of the state, as in the library: see LibraryViewModel.
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    /** A Spotify playlist to import, until its screen opens. */
    private val _spotifyImport = MutableStateFlow<String?>(null)
    val spotifyImport: StateFlow<String?> = _spotifyImport.asStateFlow()

    /** A SoundCloud link to open, until its screen opens. */
    private val _soundCloudLink = MutableStateFlow<String?>(null)
    val soundCloudLink: StateFlow<String?> = _soundCloudLink.asStateFlow()

    fun onSoundCloudOpened() {
        _soundCloudLink.value = null
        onLeaveSearch()
    }

    fun onSpotifyImportOpened() {
        _spotifyImport.value = null
        onLeaveSearch()
    }

    private val _state = MutableStateFlow(AddUiState())
    val state: StateFlow<AddUiState> =
        combine(_state, playlists.playlists()) { state, playlists -> state.copy(playlists = playlists) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AddUiState())

    private var searching: Job? = null

    /** The playlists to choose from may have changed elsewhere. */
    fun onVisible() {
        viewModelScope.launch { playlists.refresh() }
    }

    // ---- sources

    fun onOpenYouTube() = _state.update { it.copy(youTubeOpen = true) }

    fun onCloseYouTube() {
        onLeaveSearch()
        _state.update { it.copy(youTubeOpen = false) }
    }

    /** Files from the phone or Drive, for the playlist with that name if there is one. */
    fun onFilesChosen(uris: List<String>, playlist: String?) = uploads.start(uris, playlist)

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
        // SoundCloud is read with the user's own account, on its own screen.
        findSoundCloudLink(text)?.let {
            _soundCloudLink.value = it
            return
        }
        // Its tracks are looked for on YouTube and Soulseek at once, on their own screen.
        val spotify = findSpotifyPlaylist(text)
        if (spotify != null) {
            _spotifyImport.value = spotify
            return
        }
        when (val link = findYouTubeLink(text)) {
            null -> {
                _state.update { it.copy(search = SearchState.Running) }
                searching = viewModelScope.launch {
                    launch { markKnown() }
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
                    launch { markKnown() }
                    val described = youTube.describe(link.id)
                    if (described is Outcome.Success) {
                        _state.update { it.copy(search = SearchState.Found(listOf(described.value))) }
                    }
                }
            }
            is YouTubeLink.Playlist -> openList { youTube.playlist(link.url) }
        }
    }

    /** A whole playlist, all of it chosen but what is already here. */
    private fun openList(read: suspend () -> Outcome<VideoList>) {
        _state.update { it.copy(search = SearchState.Running) }
        searching = viewModelScope.launch {
            // First, so that all there is to download can be chosen at once.
            val marking = launch { markKnown() }
            val result = read()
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

    fun onLeaveSearch() = onQueryChange("")

    /** Text from another app: a YouTube or Spotify link to download, or something to search for. */
    fun onShared(text: String) {
        onOpenYouTube()
        if (findSpotifyPlaylist(text) != null || findSoundCloudLink(text) != null) {
            _query.value = text
            return onSearch()
        }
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
    private suspend fun markKnown() = coroutineScope {
        val recent = async { downloads.recent() }
        val ids = youTube.downloadedVideoIds()
        val latest = recent.await()
        _state.update {
            it.copy(
                downloadedBefore = if (ids is Outcome.Success) ids.value else it.downloadedBefore,
                downloads = if (latest is Outcome.Success) latest.value else it.downloads,
            ).choosing(it.selection)
        }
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
            when (result) {
                // Everything stays selected, to try again.
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    monitor.look()
                    _message.value = UiMessage.DownloadsStarted(result.value)
                    _state.update { it.copy(selection = it.selection - chosen.mapTo(HashSet()) { video -> video.id }) }
                    // Unless the user is already on to something else.
                    if (_state.value.search is SearchState.Found && _state.value.selection.isEmpty()) onCloseYouTube() else markKnown()
                }
            }
        }
    }

    fun onMessageShown() { _message.value = null }
}
