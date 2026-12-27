package com.beatvault.app.ui.dj

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.ColorFx
import com.beatvault.app.dj.DjInput
import com.beatvault.app.dj.PadMode
import com.beatvault.app.dj.Routing
import com.beatvault.core.library.LibraryRepository
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.library.Track
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.library.TrackSort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Normalizer
import javax.inject.Inject

/** What the DJ mode's screen shows of the decks and the mixer at one moment. */
data class DjPanel(
    val decks: List<DjEngine.Live>,
    val volume: List<Float>,
    val high: List<Float>,
    val mid: List<Float>,
    val low: List<Float>,
    val filter: List<Float>,
    val crossfader: Float,
    val headphonesMaster: Boolean,
    /**
     * Where each of the controller's faders and knobs is while it waits to be picked up,
     * by [DjInput.Control] and deck; NaN where it counts, or there is no controller.
     */
    val ghosts: List<Float> = emptyList(),
) {
    fun ghost(control: DjInput.Control, deck: Int): Float? = ghosts.getOrNull(control.ordinal * 2 + deck)?.takeUnless { it.isNaN() }
}

/** The DJ mode lives as long as this does: it starts the engine and stops it when it goes. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class DjViewModel @Inject constructor(
    private val engine: DjEngine,
    library: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
) : ViewModel() {
    val state: StateFlow<DjEngine.State> = engine.state

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Where the tracks are chosen from: a playlist's id, or null for all the music. */
    private val _source = MutableStateFlow<String?>(null)
    val source: StateFlow<String?> = _source.asStateFlow()

    val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Null while they are coming. A playlist's keep its order. */
    val tracks: StateFlow<List<Track>?> = combine(_source, _query.debounce(SEARCH_DEBOUNCE_MS)) { source, query -> source to query }
        .flatMapLatest { (source, query) ->
            if (source == null) {
                library.tracks(TrackFilter(query = query, sort = TrackSort.Newest))
            } else {
                val key = searchKey(query)
                playlistRepository.tracks(source).map { tracks ->
                    if (key.isEmpty()) tracks else tracks.filter { searchKey(it.title.orEmpty()).contains(key) }
                }
            }
        }
        .map<List<Track>, List<Track>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        engine.start()
        viewModelScope.launch { playlistRepository.refresh() }
    }

    fun onSource(playlistId: String?) {
        _source.value = playlistId
        if (playlistId != null) viewModelScope.launch { playlistRepository.refreshTracks(playlistId) }
    }

    fun panel(): DjPanel {
        val c = engine.controls
        return DjPanel(
            decks = listOf(engine.live(0), engine.live(1)),
            volume = c.volume.toList(),
            high = c.high.toList(),
            mid = c.mid.toList(),
            low = c.low.toList(),
            filter = c.filter.toList(),
            crossfader = c.crossfader,
            headphonesMaster = c.headphonesMaster,
            ghosts = DjInput.Control.entries.flatMap { control -> (0..1).map { d -> engine.pickup.ghost(control, d) ?: Float.NaN } },
        )
    }

    /** Where a deck is now, in the marks' milliseconds: for the waveform, on every frame. */
    fun timeMs(deck: Int): Double = engine.live(deck).timeMs

    fun onQuery(query: String) { _query.value = query }
    fun onLoad(deck: Int, track: Track) = engine.load(deck, track)
    fun onInput(input: DjInput) = engine.onInput(input)
    fun onLevel(control: DjInput.Control, deck: Int, value: Float) = engine.set(control, deck, value)
    fun onSeek(deck: Int, timeMs: Double) = engine.seek(deck, timeMs)
    fun onRouting(routing: Routing) = engine.setRouting(routing)
    fun onPadMode(deck: Int, mode: PadMode) = engine.setPadMode(deck, mode)
    fun onQuantize(on: Boolean) = engine.setQuantize(on)
    fun onColorFx(fx: ColorFx) = engine.setColorFx(fx)
    fun onRecord() = engine.toggleRecording()
    fun onMessageShown() = engine.onMessageShown()

    override fun onCleared() {
        engine.stop()
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 150L
        private val marks = Regex("\\p{Mn}+")

        /** Without accents or capitals, as the library's own search. */
        fun searchKey(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase().trim()
    }
}
