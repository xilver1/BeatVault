package com.beatvault.app.ui.imports

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.ImportDownload
import com.beatvault.core.imports.ImportSummary
import com.beatvault.core.imports.ImportTrack
import com.beatvault.core.imports.SpotifyImport
import com.beatvault.core.imports.SpotifyImports
import com.beatvault.core.imports.TrackOptions
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.DownloadSummary
import com.beatvault.core.youtube.findSpotifyPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

enum class ImportFilter { All, ToDecide, Owned }

data class ImportUiState(
    /** No link or import yet: the user pastes one, or opens a recent one. */
    val choosing: Boolean = false,
    val link: String = "",
    val linkInvalid: Boolean = false,
    /** Null until known. */
    val recent: List<ImportSummary>? = null,
    val import: SpotifyImport? = null,
    /** Why it couldn't be read or brought up to date. */
    val error: AppError? = null,
    /** The user's own choices, over the suggested ones, by position. */
    val chosen: Map<Int, Choice> = emptyMap(),
    /** Left out by the user although something was suggested. */
    val skipped: Set<Int> = emptySet(),
    val filter: ImportFilter = ImportFilter.All,
    /** The track whose options are open, and those options once they are here. */
    val detail: Int? = null,
    val options: TrackOptions? = null,
    val reviewing: Boolean = false,
    val playlistName: String = "",
    val submitting: Boolean = false,
) {
    private val tracks get() = import?.tracks.orEmpty()

    /** What the plan takes for [track]: the user's choice, else the suggested one. */
    fun choiceFor(track: ImportTrack): Choice? = when {
        !track.open -> null
        track.position in skipped -> null
        else -> chosen[track.position] ?: track.byDefault.takeUnless { track.searching }
    }

    /** What would be downloaded on confirming. Tracks still being searched wait for the next one. */
    val plan: List<Choice> get() = tracks.mapNotNull(::choiceFor)

    val fromSoulseek get() = plan.count { it is Choice.Soulseek }
    val fromYouTube get() = plan.count { it is Choice.YouTube }

    /** Found and nothing suggested: the user's to decide, or left out. */
    val toDecide get() = tracks.count { it.open && !it.searching && choiceFor(it) == null }
    val stillSearching get() = tracks.count { it.open && it.searching && it.position !in chosen }
    val owned get() = tracks.count { it.owned }

    val shown: List<ImportTrack>
        get() = when (filter) {
            ImportFilter.All -> tracks
            ImportFilter.ToDecide -> tracks.filter { it.open && !it.searching && choiceFor(it) == null }
            ImportFilter.Owned -> tracks.filter { it.owned }
        }

    val detailTrack get() = detail?.let { position -> tracks.find { it.position == position } }
}

/**
 * A Spotify playlist being imported (milestone M18): what YouTube and Soulseek have
 * of each track as it is found, a suggested source for each, and the plan the user
 * confirms. Opened with a link, it starts the import; with an id, it follows one.
 */
@HiltViewModel
class ImportViewModel @Inject constructor(
    private val imports: SpotifyImports,
    private val monitor: DownloadMonitor,
    private val saved: SavedStateHandle,
) : ViewModel() {

    private val url: String get() = saved[URL] ?: ""

    /** Kept, so that what Android closes in the background opens the same import. */
    private var importId: String?
        get() = saved.get<String>(ID)?.takeIf { it.isNotEmpty() }
        set(value) { saved[ID] = value }

    private val _state = MutableStateFlow(
        ImportUiState(
            choosing = url.isEmpty() && importId == null,
            detail = saved.get<Int>(POSITION)?.takeIf { it >= 0 },
        ),
    )
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val lookNow = Channel<Unit>(Channel.CONFLATED)
    private var reading: Job? = null

    fun onLinkChange(link: String) = _state.update { it.copy(link = link, linkInvalid = false) }

    fun onStartLink() {
        val playlist = findSpotifyPlaylist(_state.value.link)
        if (playlist == null) {
            _state.update { it.copy(linkInvalid = true) }
            return
        }
        saved[URL] = playlist
        _state.update { it.copy(choosing = false, error = null) }
        lookNow.trySend(Unit)
    }

    fun onOpenRecent(id: String) {
        importId = id
        _state.update { it.copy(choosing = false, error = null) }
        lookNow.trySend(Unit)
    }

    fun onFilterChange(filter: ImportFilter) = _state.update { it.copy(filter = filter) }

    fun onOpen(position: Int) {
        _state.update { it.copy(detail = position, options = null) }
        readOptions(position)
    }

    fun onCloseDetail() {
        reading?.cancel()
        _state.update { it.copy(detail = null, options = null) }
    }

    fun onChoose(choice: Choice) = _state.update {
        it.copy(chosen = it.chosen + (choice.position to choice), skipped = it.skipped - choice.position)
    }

    /** Leaves the track at [position] out of the plan. */
    fun onSkip(position: Int) = _state.update { it.copy(chosen = it.chosen - position, skipped = it.skipped + position) }

    fun onReview() = _state.update {
        it.copy(reviewing = true, playlistName = it.playlistName.ifEmpty { it.import?.title.orEmpty() })
    }

    fun onCloseReview() = _state.update { it.copy(reviewing = false) }

    fun onPlaylistNameChange(name: String) = _state.update { it.copy(playlistName = name) }

    fun onConfirm() {
        val state = _state.value
        val id = importId ?: return
        val plan = state.plan
        if (state.submitting || plan.isEmpty() && state.owned == 0) return
        _state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            val name = state.playlistName.trim().takeIf { state.import?.playlistId == null && it.isNotEmpty() }
            val result = imports.plan(id, name, plan)
            _state.update { it.copy(submitting = false) }
            when (result) {
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
                is Outcome.Success -> {
                    val planned = plan.mapTo(HashSet()) { it.position }
                    _state.update { it.copy(reviewing = false, chosen = it.chosen - planned) }
                    monitor.look()
                    _message.value = UiMessage.DownloadsStarted(
                        DownloadSummary(started = result.value.queued, reused = result.value.filed),
                    )
                }
            }
            lookNow.trySend(Unit)
        }
    }

    fun onRetry() = lookNow.trySend(Unit)

    fun onMessageShown() { _message.value = null }

    private fun readOptions(position: Int) {
        val id = importId ?: return
        reading?.cancel()
        reading = viewModelScope.launch {
            when (val result = imports.options(id, position)) {
                is Outcome.Success -> _state.update { if (it.detail == position) it.copy(options = result.value) else it }
                is Outcome.Failure -> _message.value = UiMessage.Failed(result.error)
            }
        }
    }

    /** Keeps the import up to date until cancelled, which is when it goes out of sight. */
    suspend fun follow() {
        while (true) {
            val wait = when (val id = importId) {
                null -> start()
                else -> lookAt(id)
            }
            if (wait == NEVER) lookNow.receive() else withTimeoutOrNull(wait) { lookNow.receive() }
        }
    }

    private suspend fun start(): Duration {
        if (url.isEmpty()) {
            val recent = imports.recent()
            _state.update { if (recent is Outcome.Success) it.copy(recent = recent.value) else it }
            return NEVER
        }
        return when (val started = imports.start(url)) {
            is Outcome.Success -> {
                importId = started.value
                Duration.ZERO
            }
            // Not again by itself: each try is a new import.
            is Outcome.Failure -> {
                _state.update { it.copy(error = started.error) }
                NEVER
            }
        }
    }

    private suspend fun lookAt(id: String): Duration {
        val result = imports.get(id)
        val detail = _state.value.detail
        return when (result) {
            is Outcome.Failure -> {
                _state.update { it.copy(error = result.error) }
                RETRY_EVERY
            }
            is Outcome.Success -> {
                val before = _state.value.import?.tracks?.find { it.position == detail }
                _state.update { it.copy(import = result.value, error = null) }
                // What was open has found more meanwhile.
                val now = result.value.tracks.find { it.position == detail }
                if (detail != null && (_state.value.options == null || before?.searching == true && now?.searching == false)) {
                    readOptions(detail)
                }
                val tracks = result.value.tracks
                when {
                    tracks.any { it.searching } -> SEARCHING_EVERY
                    tracks.any { it.download?.state.let { s -> s == ImportDownload.State.Queued || s == ImportDownload.State.Downloading } } ->
                        DOWNLOADING_EVERY
                    else -> NEVER
                }
            }
        }
    }

    internal companion object {
        /** The route's arguments: a link to start from, or an import to follow, and a track to open. */
        const val URL = "url"
        const val ID = "id"
        const val POSITION = "position"

        val SEARCHING_EVERY = 3.seconds
        val DOWNLOADING_EVERY = 10.seconds
        val RETRY_EVERY = 10.seconds
        val NEVER = Duration.INFINITE
    }
}

