package com.beatvault.app.ui.soundcloud

import androidx.lifecycle.SavedStateHandle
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
import com.beatvault.core.soundcloud.SoundCloud
import com.beatvault.core.soundcloud.SoundCloudPlaylist
import com.beatvault.core.soundcloud.SoundCloudTrack
import com.beatvault.core.soundcloud.TrackList
import com.beatvault.core.soundcloud.TrackPage
import com.beatvault.core.soundcloud.findSoundCloudLink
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

/** Whether the server can read SoundCloud as the user. */
sealed interface SoundCloudAccount {
    data object Checking : SoundCloudAccount

    /** The sign-in window is on screen. [expired]: there was a session, and SoundCloud ended it. */
    data class SigningIn(val expired: Boolean) : SoundCloudAccount

    /** The window got the session: it is on its way to the server. */
    data object Saving : SoundCloudAccount
    data object Ready : SoundCloudAccount
    data class Failed(val error: AppError) : SoundCloudAccount
}

enum class SoundCloudTab { Likes, Playlists, Search }

/** Tracks read a page at a time. Null [tracks]: none read yet. */
data class Listing(
    val tracks: List<SoundCloudTrack>? = null,
    val next: String? = null,
    val loading: Boolean = false,
    val error: AppError? = null,
) {
    /** A page more; a track the pages repeat stays where it first was. */
    fun with(page: TrackPage): Listing {
        val known = tracks.orEmpty()
        val urls = known.mapTo(HashSet()) { it.url }
        return copy(tracks = known + page.tracks.filter { it.url !in urls }, next = page.next, loading = false, error = null)
    }
}

/** A playlist, or what a link leads to, open over the tabs. */
data class Opened(val title: String, val url: String, val tracks: List<SoundCloudTrack>? = null, val error: AppError? = null)

data class SoundCloudUiState(
    val account: SoundCloudAccount = SoundCloudAccount.Checking,
    val tab: SoundCloudTab = SoundCloudTab.Likes,
    val likes: Listing = Listing(),
    val playlists: List<SoundCloudPlaylist>? = null,
    val playlistsLoading: Boolean = false,
    val playlistsError: AppError? = null,
    /** What was searched for, once it was. */
    val searched: String? = null,
    val search: Listing = Listing(),
    val opened: Opened? = null,
    /** Pages of the tracks to download. */
    val selection: Set<String> = emptySet(),
    val submitting: Boolean = false,
    val downloads: List<Download> = emptyList(),
    val downloadedBefore: Set<String> = emptySet(),
    /** The library's, to download into. */
    val libraryPlaylists: List<Playlist> = emptyList(),
) {
    /** What is on screen: the open playlist, or the tab's tracks. */
    val shown: List<SoundCloudTrack>
        get() = opened?.tracks ?: when (tab) {
            SoundCloudTab.Likes -> likes.tracks.orEmpty()
            SoundCloudTab.Search -> search.tracks.orEmpty()
            SoundCloudTab.Playlists -> emptyList()
        }

    fun statusOf(track: SoundCloudTrack): VideoStatus {
        val stage = downloads.find { it.url == track.url }?.stage
        return when {
            stage == DownloadStage.Queued || stage == DownloadStage.Downloading -> VideoStatus.Downloading
            track.url in downloadedBefore || stage != null && stage != DownloadStage.Failed -> VideoStatus.Owned
            else -> VideoStatus.New
        }
    }

    /** Whether it can be chosen: SoundCloud gives it, and it isn't here or on its way. */
    fun canChoose(track: SoundCloudTrack) = track.quality.downloadable && statusOf(track) == VideoStatus.New
}

/** Milestone M25: the user's SoundCloud, read and downloaded with their own account. */
@HiltViewModel
class SoundCloudViewModel @Inject constructor(
    private val soundCloud: SoundCloud,
    private val downloads: Downloads,
    private val playlists: PlaylistRepository,
    private val monitor: DownloadMonitor,
    saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(SoundCloudUiState())
    val state: StateFlow<SoundCloudUiState> =
        combine(_state, playlists.playlists()) { state, playlists -> state.copy(libraryPlaylists = playlists) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SoundCloudUiState())

    // Apart from the rest of the state, as in the library: see LibraryViewModel.
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    /** A link shared from SoundCloud's app, to open once signed in. */
    private var link: String? = saved.get<String>(LINK)?.takeIf { it.isNotEmpty() }

    private var searching: Job? = null
    private var opening: Job? = null

    init {
        check()
    }

    /** Asks the server whether it has a session of the user's. */
    fun check() {
        _state.update { it.copy(account = SoundCloudAccount.Checking) }
        viewModelScope.launch {
            when (val status = soundCloud.status()) {
                is Outcome.Failure -> _state.update { it.copy(account = SoundCloudAccount.Failed(status.error)) }
                is Outcome.Success -> when (status.value) {
                    SoundCloud.Status.Connected -> ready()
                    SoundCloud.Status.Expired -> signIn(expired = true)
                    SoundCloud.Status.Missing -> signIn(expired = false)
                }
            }
        }
    }

    private fun signIn(expired: Boolean) = _state.update {
        // Nothing read with the old session is any use now.
        SoundCloudUiState(account = SoundCloudAccount.SigningIn(expired), tab = it.tab)
    }

    private fun ready() {
        _state.update { it.copy(account = SoundCloudAccount.Ready) }
        viewModelScope.launch { playlists.refresh() }
        viewModelScope.launch { markKnown() }
        link?.let {
            link = null
            open(it, it)
        }
        if (_state.value.likes.tracks == null) onMoreLikes()
    }

    /** What the sign-in window found: the session's token. */
    fun onSignedIn(token: String) {
        if (_state.value.account !is SoundCloudAccount.SigningIn) return
        _state.update { it.copy(account = SoundCloudAccount.Saving) }
        viewModelScope.launch {
            when (val saved = soundCloud.signIn(token)) {
                is Outcome.Success -> ready()
                is Outcome.Failure -> {
                    _message.value = UiMessage.Failed(saved.error)
                    signIn(expired = false)
                }
            }
        }
    }

    fun onSignOut(done: () -> Unit) {
        viewModelScope.launch {
            when (val result = soundCloud.signOut()) {
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> done()
            }
        }
    }

    /** SoundCloud ended the session halfway: back to the window. Other failures stay where they happened. */
    private fun AppError.ended(): Boolean {
        if (this != AppError.SoundCloudSignIn) return false
        signIn(expired = true)
        return true
    }

    // ---- tabs

    fun onTab(tab: SoundCloudTab) {
        _state.update { it.copy(tab = tab, opened = null, selection = emptySet()) }
        if (tab == SoundCloudTab.Playlists && _state.value.playlists == null) onLoadPlaylists()
    }

    fun onMoreLikes() {
        val likes = _state.value.likes
        if (likes.loading || likes.tracks != null && likes.next == null) return
        _state.update { it.copy(likes = it.likes.copy(loading = true, error = null)) }
        viewModelScope.launch {
            val page = soundCloud.likes(likes.next)
            _state.update {
                when (page) {
                    is Outcome.Success -> it.copy(likes = it.likes.with(page.value))
                    is Outcome.Failure -> it.copy(likes = it.likes.copy(loading = false, error = page.error))
                }
            }
            if (page is Outcome.Failure) page.error.ended()
        }
    }

    fun onLoadPlaylists() {
        _state.update { it.copy(playlistsLoading = true, playlistsError = null) }
        viewModelScope.launch {
            val found = soundCloud.playlists()
            _state.update {
                when (found) {
                    is Outcome.Success -> it.copy(playlists = found.value, playlistsLoading = false)
                    is Outcome.Failure -> it.copy(playlistsError = found.error, playlistsLoading = false)
                }
            }
            if (found is Outcome.Failure) found.error.ended()
        }
    }

    // ---- search

    fun onQueryChange(query: String) {
        _query.value = query
    }

    /** Searches SoundCloud, or opens what a pasted link leads to. */
    fun onSearch() {
        val text = _query.value.trim()
        if (text.isEmpty()) return
        findSoundCloudLink(text)?.let { return open(it, it) }
        searching?.cancel()
        _state.update { it.copy(searched = text, search = Listing(loading = true), selection = emptySet()) }
        searching = viewModelScope.launch { searchPage(text, null) }
    }

    fun onMoreResults() {
        val state = _state.value
        val searched = state.searched ?: return
        if (state.search.loading || state.search.next == null) return
        _state.update { it.copy(search = it.search.copy(loading = true, error = null)) }
        searching = viewModelScope.launch { searchPage(searched, state.search.next) }
    }

    private suspend fun searchPage(text: String, next: String?) {
        val page = soundCloud.search(text, next)
        _state.update {
            when (page) {
                is Outcome.Success -> it.copy(search = it.search.with(page.value))
                is Outcome.Failure -> it.copy(search = it.search.copy(loading = false, error = page.error))
            }
        }
        if (page is Outcome.Failure) page.error.ended()
    }

    // ---- a playlist

    fun onOpen(playlist: SoundCloudPlaylist) = open(playlist.title, playlist.url)

    private fun open(title: String, url: String) {
        opening?.cancel()
        _state.update { it.copy(opened = Opened(title, url), selection = emptySet()) }
        opening = viewModelScope.launch {
            val marking = launch { markKnown() }
            val read = soundCloud.open(url)
            marking.join()
            _state.update {
                when (read) {
                    // All there is to download, chosen at once.
                    is Outcome.Success -> it.copy(opened = read.value.asOpened(it.opened)).choosing(read.value.tracks)
                    is Outcome.Failure -> it.copy(opened = it.opened?.copy(error = read.error))
                }
            }
            if (read is Outcome.Failure) read.error.ended()
        }
    }

    /** A link to one track has no title of its own: the track's is better than the link. */
    private fun TrackList.asOpened(before: Opened?) =
        Opened(title = title.ifEmpty { before?.title.orEmpty() }, url = url, tracks = tracks)

    fun onRetryOpen() {
        _state.value.opened?.let { open(it.title, it.url) }
    }

    fun onClose() {
        opening?.cancel()
        _state.update { it.copy(opened = null, selection = emptySet()) }
    }

    // ---- choosing

    private fun SoundCloudUiState.choosing(tracks: List<SoundCloudTrack>) =
        copy(selection = tracks.filter(::canChoose).mapTo(HashSet()) { it.url })

    fun onToggle(track: SoundCloudTrack) = _state.update {
        when {
            track.url in it.selection -> it.copy(selection = it.selection - track.url)
            it.canChoose(track) -> it.copy(selection = it.selection + track.url)
            else -> it
        }
    }

    /** Chooses all there is to download on screen, or nothing if it already is. */
    fun onToggleAll() = _state.update {
        val all = it.shown.filter(it::canChoose).mapTo(HashSet()) { track -> track.url }
        it.copy(selection = if (all == it.selection) emptySet() else all)
    }

    /** Lets go of what turned out to be here already. */
    private fun SoundCloudUiState.keepingChoosable() =
        copy(selection = shown.filter { it.url in selection && canChoose(it) }.mapTo(HashSet()) { it.url })

    /** Without this the lists still work, so a failure is not worth a message. */
    private suspend fun markKnown() = coroutineScope {
        val recent = async { downloads.recent() }
        val urls = soundCloud.downloadedUrls()
        val latest = recent.await()
        _state.update {
            it.copy(
                downloadedBefore = if (urls is Outcome.Success) urls.value else it.downloadedBefore,
                downloads = if (latest is Outcome.Success) latest.value else it.downloads,
            ).keepingChoosable()
        }
    }

    // ---- download

    fun onDownload(playlist: Playlist?) = submit { Outcome.Success(listOfNotNull(playlist?.id)) }

    fun onDownloadToNew(name: String) = submit { playlists.createOrExtend(name).map { listOf(it) } }

    private fun submit(playlistIds: suspend () -> Outcome<List<String>>) {
        val state = _state.value
        val shown = state.shown
        val chosen = shown.filter { it.url in state.selection }
        if (chosen.isEmpty() || state.submitting) return
        // A playlist is wanted whole: what is already here goes along, only to be filed with the rest.
        val owned = if (state.opened == null) emptyList() else shown.filter { state.statusOf(it) == VideoStatus.Owned }
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val result = when (val ids = playlistIds()) {
                is Outcome.Success -> {
                    val wanted = if (ids.value.isEmpty()) chosen else shown.filter { it in chosen || it in owned }
                    soundCloud.download(wanted, ids.value)
                }
                is Outcome.Failure -> ids
            }
            _state.update { it.copy(submitting = false) }
            when (result) {
                // Everything stays chosen, to try again.
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    monitor.look()
                    _message.value = UiMessage.DownloadsStarted(result.value)
                    _state.update { it.copy(selection = it.selection - chosen.mapTo(HashSet()) { track -> track.url }) }
                    markKnown()
                }
            }
        }
    }

    fun onMessageShown() { _message.value = null }

    internal companion object {
        /** The route's argument: see SoundCloudDestination. */
        const val LINK = "link"
    }
}
