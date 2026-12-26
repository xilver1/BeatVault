package com.beatvault.app.ui.dj

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.DjInput
import com.beatvault.app.dj.Routing
import com.beatvault.app.ui.components.BvScrollingWaveform
import com.beatvault.app.ui.components.BvWaveform
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.Track
import kotlin.math.roundToInt

object DjTags {
    const val SCREEN = "dj_screen"
    const val LIBRARY = "dj_library"
    const val EXIT = "dj_exit"
    const val SOURCES = "dj_sources"
}

/** What the screen asks for. */
data class DjActions(
    val onExit: () -> Unit = {},
    val onInput: (DjInput) -> Unit = {},
    val onLevel: (DjInput.Control, Int, Float) -> Unit = { _, _, _ -> },
    val onSeek: (Int, Double) -> Unit = { _, _ -> },
    val onLoad: (Int, Track) -> Unit = { _, _ -> },
    val onQuery: (String) -> Unit = {},
    /** A playlist's id, or null for all the music. */
    val onSource: (String?) -> Unit = {},
    val onRouting: (Routing) -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun DjRoute(onExit: () -> Unit, viewModel: DjViewModel = hiltViewModel()) {
    FullScreenLandscape()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val source by viewModel.source.collectAsStateWithLifecycle()
    // Read on every frame: the knobs move with the controller's.
    val panel by produceState(viewModel.panel()) {
        while (true) withFrameMillis { value = viewModel.panel() }
    }
    BackHandler(onBack = onExit)
    DjScreen(
        state = state,
        panel = panel,
        position = viewModel::timeMs,
        tracks = tracks,
        query = query,
        playlists = playlists,
        source = source,
        actions = DjActions(
            onExit = onExit,
            onInput = viewModel::onInput,
            onLevel = viewModel::onLevel,
            onSeek = viewModel::onSeek,
            onLoad = viewModel::onLoad,
            onQuery = viewModel::onQuery,
            onSource = viewModel::onSource,
            onRouting = viewModel::onRouting,
            onMessageShown = viewModel::onMessageShown,
        ),
    )
}

/** Sideways, without the system's bars, and the screen on: as long as the mode is open. */
@Composable
private fun FullScreenLandscape() {
    val view = LocalView.current
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val window = activity?.window
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            bars?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

@Composable
fun DjScreen(
    state: DjEngine.State,
    panel: DjPanel,
    position: (Int) -> Double,
    tracks: List<Track>?,
    query: String,
    actions: DjActions,
    playlists: List<Playlist> = emptyList(),
    source: String? = null,
) {
    var browsing by rememberSaveable { mutableStateOf(state.decks.all { it.track == null }) }
    Column(
        Modifier
            .fillMaxSize()
            .background(DjColors.background)
            .safeDrawingPadding()
            .padding(horizontal = 6.dp)
            .testTag(DjTags.SCREEN),
    ) {
        TopBar(state, panel, browsing, onBrowse = { browsing = !browsing }, actions)
        Message(state.message, actions.onMessageShown)
        for (d in 0..1) {
            Wave(d, state.decks[d], panel.decks[d], { position(d) }, actions)
            Spacer(Modifier.height(2.dp))
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Deck(0, state.decks[0], panel.decks[0], actions, Modifier.weight(1f))
                Mixer(panel, actions)
                Deck(1, state.decks[1], panel.decks[1], actions, Modifier.weight(1f))
            }
            if (browsing) {
                Library(tracks, query, playlists, source, state, actions, onClose = { browsing = false })
            }
        }
    }
}

@Composable
private fun TopBar(state: DjEngine.State, panel: DjPanel, browsing: Boolean, onBrowse: () -> Unit, actions: DjActions) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onExit, modifier = Modifier.testTag(DjTags.EXIT)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dj_exit), tint = DjColors.text)
        }
        Icon(painterResource(R.drawable.ic_dj), null, tint = DjColors.deckA, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.dj_title).uppercase(), color = DjColors.text, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 13.sp)
        Spacer(Modifier.width(14.dp))
        Status(state.controller ?: stringResource(R.string.dj_no_controller), ok = state.controller != null)
        Spacer(Modifier.width(8.dp))
        Status(
            text = stringResource(if (state.usbOutput) R.string.dj_output_usb else R.string.dj_output_phone),
            ok = state.usbOutput,
            description = state.output?.let { stringResource(R.string.dj_output_where, it) },
        )
        Spacer(Modifier.weight(1f))
        if (panel.headphonesMaster) {
            Text(stringResource(R.string.dj_headphones_master), color = DjColors.cue, fontSize = 11.sp)
            Spacer(Modifier.width(8.dp))
        }
        RoutingChoice(state.routing, actions.onRouting)
        Spacer(Modifier.width(8.dp))
        DjButton(
            text = stringResource(R.string.dj_library),
            lit = browsing,
            color = DjColors.deckA,
            onPress = { down -> if (down) onBrowse() },
            modifier = Modifier.height(30.dp).width(96.dp).testTag(DjTags.LIBRARY),
        )
    }
}

@Composable
private fun Status(text: String, ok: Boolean, description: String? = null) {
    Row(
        Modifier.semantics { if (description != null) contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (ok) DjColors.play else DjColors.line, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(text.removePrefix("«").substringBefore("»"), color = if (ok) DjColors.text else DjColors.dim, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun RoutingChoice(routing: Routing, onRouting: (Routing) -> Unit) {
    val description = stringResource(R.string.dj_routing_description)
    Row(
        Modifier
            .border(1.dp, DjColors.line, RoundedCornerShape(6.dp))
            .semantics { contentDescription = description },
    ) {
        for ((option, text) in listOf(
            Routing.Stereo to R.string.dj_routing_stereo,
            Routing.Split to R.string.dj_routing_split,
            Routing.SplitSwapped to R.string.dj_routing_split_swapped,
        )) {
            val on = option == routing
            Text(
                stringResource(text),
                color = if (on) DjColors.background else DjColors.dim,
                fontSize = 11.sp,
                modifier = Modifier
                    .background(if (on) DjColors.deckB else Color.Transparent, RoundedCornerShape(6.dp))
                    .clickable { onRouting(option) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun Message(message: DjEngine.Message?, onShown: () -> Unit) {
    if (message == null) return
    LaunchedEffect(message) {
        kotlinx.coroutines.delay(3_000)
        onShown()
    }
    val text = when (message) {
        DjEngine.Message.DeckPlaying -> R.string.dj_message_deck_playing
        DjEngine.Message.LoadFailed -> R.string.dj_message_load_failed
        DjEngine.Message.SyncNoGrid -> R.string.dj_message_sync_no_grid
        DjEngine.Message.SyncOutOfRange -> R.string.dj_message_sync_range
    }
    Text(
        stringResource(text),
        color = DjColors.background,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().background(DjColors.cue, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun Wave(deck: Int, info: DjEngine.DeckInfo, live: DjEngine.Live, position: () -> Double, actions: DjActions) {
    var zoom by rememberSaveable { mutableFloatStateOf(DJ_ZOOM) }
    val name = DjEngine.deckName(deck)
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(18.dp).fillMaxHeight().background(DjColors.deck(deck).copy(alpha = 0.18f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(name, color = DjColors.deck(deck), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f).fillMaxHeight().background(DjColors.panel, RoundedCornerShape(4.dp))) {
            if (info.track != null) {
                BvScrollingWaveform(
                    waveform = info.waveform,
                    grid = info.marks?.grid,
                    cues = info.marks?.marks?.cues.orEmpty(),
                    durationMs = live.durationMs,
                    position = position,
                    playing = true,
                    restingAt = live.timeMs,
                    zoom = zoom,
                    onZoom = { zoom = it },
                    label = stringResource(R.string.dj_wave, name),
                    value = clock(live.timeMs),
                    onScrub = {},
                    onSeek = { actions.onSeek(deck, it) },
                    modifier = Modifier.fillMaxSize(),
                    smooth = false,
                )
            }
        }
    }
}

@Composable
private fun Deck(deck: Int, info: DjEngine.DeckInfo, live: DjEngine.Live, actions: DjActions, modifier: Modifier) {
    val color = DjColors.deck(deck)
    val name = DjEngine.deckName(deck)
    Row(
        modifier.fillMaxHeight().background(DjColors.panel, RoundedCornerShape(8.dp)).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (deck == 1) Tempo(deck, live, actions)
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TrackLine(deck, info, live, color)
            BvWaveform(
                waveform = info.waveform,
                progress = if (live.durationMs > 0) (live.timeMs / live.durationMs).toFloat().coerceIn(0f, 1f) else 0f,
                label = stringResource(R.string.dj_overview, name),
                value = clock(live.timeMs),
                onScrub = {},
                onSeek = { f -> actions.onSeek(deck, f * live.durationMs) },
                cues = info.marks?.marks?.cues.orEmpty(),
                height = 26.dp,
            )
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val loaded = info.track != null && !info.loading
                DjButton(
                    stringResource(R.string.dj_cue),
                    lit = loaded && live.atCue,
                    color = DjColors.cue,
                    onPress = { down -> actions.onInput(DjInput.Cue(deck, down)) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                DjButton(
                    if (live.playing) "❚❚" else "▶",
                    lit = live.playing,
                    color = DjColors.play,
                    onPress = { down -> if (down) actions.onInput(DjInput.Play(deck)) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    description = stringResource(if (live.playing) R.string.dj_pause else R.string.dj_play),
                )
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DjButton(
                        stringResource(R.string.dj_sync),
                        lit = live.synced,
                        color = color,
                        onPress = { down -> if (down) actions.onInput(DjInput.Sync(deck)) },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    DjButton(
                        stringResource(R.string.dj_headphones),
                        lit = live.headphones,
                        color = DjColors.cue,
                        onPress = { down -> if (down) actions.onInput(DjInput.HeadphonesCue(deck)) },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
            Pads(deck, info, actions)
        }
        if (deck == 0) Tempo(deck, live, actions)
    }
}

@Composable
private fun TrackLine(deck: Int, info: DjEngine.DeckInfo, live: DjEngine.Live, color: Color) {
    val track = info.track
    Column {
        Text(
            when {
                track == null -> stringResource(R.string.dj_empty_deck, DjEngine.deckName(deck))
                else -> track.title ?: track.hash.take(12)
            },
            color = if (track == null) DjColors.dim else DjColors.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            val numbers = BvTheme.type.numericSmall.copy(fontSize = 11.sp)
            Text(live.bpm?.let { stringResource(R.string.dj_bpm, it) } ?: stringResource(R.string.dj_no_bpm), color = color, style = numbers)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.dj_tempo_value, live.tempo * 8), color = DjColors.dim, style = numbers)
            Spacer(Modifier.weight(1f))
            val note = when {
                info.loading -> stringResource(R.string.dj_loading)
                info.failed -> stringResource(R.string.dj_load_failed)
                track != null && live.decoded < 1f -> stringResource(R.string.dj_decoding, (live.decoded * 100).roundToInt())
                else -> null
            }
            if (note != null) {
                Text(note, color = DjColors.dim, fontSize = 10.sp)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.dj_remaining, clock((live.durationMs - live.timeMs).coerceAtLeast(0.0))), color = DjColors.text, style = numbers)
        }
    }
}

@Composable
private fun Pads(deck: Int, info: DjEngine.DeckInfo, actions: DjActions) {
    val cues = info.marks?.marks
    Row(Modifier.fillMaxWidth().height(26.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (p in 0..7) {
            val cue = cues?.cue(p + 1)
            val letter = ('A' + p).toString()
            val tint = cue?.let { com.beatvault.app.ui.components.cueColor(it.color, BvTheme.colors.cue) } ?: DjColors.deck(deck)
            DjButton(
                letter,
                lit = cue != null,
                color = tint,
                onPress = { down -> actions.onInput(DjInput.Pad(deck, p, shift = false, down = down)) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                description = stringResource(if (cue != null) R.string.dj_pad else R.string.dj_pad_empty, letter),
            )
        }
    }
}

@Composable
private fun Tempo(deck: Int, live: DjEngine.Live, actions: DjActions) {
    DjFader(
        value = ((live.tempo + 1) / 2).toFloat(),
        onValue = { actions.onLevel(DjInput.Control.Tempo, deck, it) },
        label = stringResource(R.string.dj_tempo),
        color = DjColors.deck(deck),
        modifier = Modifier.width(26.dp).fillMaxHeight(),
        rest = 0.5f,
        inverted = true,
    )
}

@Composable
private fun RowScope.Mixer(panel: DjPanel, actions: DjActions) {
    Column(
        Modifier.width(196.dp).fillMaxHeight().background(DjColors.panel, RoundedCornerShape(8.dp)).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in 0..1) {
                val color = DjColors.deck(d)
                val knobs = @Composable {
                    Column(verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight()) {
                        DjKnob(panel.high[d], { actions.onLevel(DjInput.Control.High, d, it) }, stringResource(R.string.dj_high), color, size = 28.dp)
                        DjKnob(panel.mid[d], { actions.onLevel(DjInput.Control.Mid, d, it) }, stringResource(R.string.dj_mid), color, size = 28.dp)
                        DjKnob(panel.low[d], { actions.onLevel(DjInput.Control.Low, d, it) }, stringResource(R.string.dj_low), color, size = 28.dp)
                        DjKnob(panel.filter[d], { actions.onLevel(DjInput.Control.Filter, d, it) }, stringResource(R.string.dj_filter), DjColors.text, size = 28.dp)
                    }
                }
                val fader = @Composable {
                    DjFader(
                        panel.volume[d],
                        { actions.onLevel(DjInput.Control.Volume, d, it) },
                        stringResource(R.string.dj_volume) + " " + DjEngine.deckName(d),
                        color,
                        Modifier.width(28.dp).fillMaxHeight(),
                    )
                }
                if (d == 0) {
                    knobs()
                    fader()
                } else {
                    fader()
                    knobs()
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        DjFader(
            panel.crossfader,
            { actions.onLevel(DjInput.Control.Crossfader, 0, it) },
            stringResource(R.string.dj_crossfader),
            DjColors.text,
            Modifier.fillMaxWidth().height(28.dp),
            horizontal = true,
        )
    }
}

@Composable
private fun Library(
    tracks: List<Track>?,
    query: String,
    playlists: List<Playlist>,
    source: String?,
    state: DjEngine.State,
    actions: DjActions,
    onClose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxSize()
            .background(DjColors.background, RoundedCornerShape(8.dp))
            // Nothing under it is touched through it.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .border(1.dp, DjColors.line, RoundedCornerShape(8.dp))
            .padding(6.dp),
    ) {
        Sources(playlists, source, actions.onSource)
        Spacer(Modifier.width(6.dp))
        Tracks(tracks, query, inPlaylist = source != null, state, actions, onClose, Modifier.weight(1f))
    }
}

/** All the music, then each playlist: as rekordbox's tree, but flat. */
@Composable
private fun Sources(playlists: List<Playlist>, source: String?, onSource: (String?) -> Unit) {
    LazyColumn(
        Modifier
            .width(180.dp)
            .fillMaxHeight()
            .background(DjColors.panel, RoundedCornerShape(6.dp))
            .testTag(DjTags.SOURCES),
    ) {
        item(key = "all") {
            SourceRow(stringResource(R.string.dj_all_music), null, selected = source == null, icon = R.drawable.ic_library_music) { onSource(null) }
        }
        items(playlists, key = { it.id }) { playlist ->
            SourceRow(playlist.name, playlist.trackCount, selected = source == playlist.id, icon = R.drawable.ic_queue_music) { onSource(playlist.id) }
        }
    }
}

@Composable
private fun SourceRow(name: String, count: Int?, selected: Boolean, icon: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(if (selected) DjColors.deckA.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = if (selected) DjColors.deckA else DjColors.dim, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            name,
            color = if (selected) DjColors.text else DjColors.dim,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null) Text("$count", color = DjColors.dim, style = BvTheme.type.numericSmall)
    }
}

@Composable
private fun Tracks(
    tracks: List<Track>?,
    query: String,
    inPlaylist: Boolean,
    state: DjEngine.State,
    actions: DjActions,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = actions.onQuery,
                placeholder = { Text(stringResource(if (inPlaylist) R.string.dj_search_playlist else R.string.dj_search), fontSize = 13.sp) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DjColors.deckA,
                    unfocusedBorderColor = DjColors.line,
                    focusedTextColor = DjColors.text,
                    unfocusedTextColor = DjColors.text,
                ),
                modifier = Modifier.weight(1f).height(48.dp),
            )
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dj_library_close), tint = DjColors.text)
            }
        }
        if (tracks != null && tracks.isEmpty()) {
            val empty = if (inPlaylist && query.isBlank()) R.string.dj_empty_playlist else R.string.dj_no_tracks
            Text(stringResource(empty), color = DjColors.dim, modifier = Modifier.padding(8.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(tracks.orEmpty(), key = { it.hash }) { track ->
                LibraryRow(track, state, onLoad = { deck ->
                    actions.onLoad(deck, track)
                    onClose()
                })
            }
        }
    }
}

@Composable
private fun LibraryRow(track: Track, state: DjEngine.State, onLoad: (Int) -> Unit) {
    val title = track.title ?: track.hash.take(12)
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        for (d in 0..1) {
            val name = DjEngine.deckName(d)
            val description = stringResource(R.string.dj_load_description, title, name)
            Box(
                Modifier
                    .size(34.dp)
                    .background(DjColors.deck(d).copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                    .border(1.dp, DjColors.deck(d), RoundedCornerShape(6.dp))
                    .semantics { contentDescription = description }
                    .clickable { onLoad(d) },
                contentAlignment = Alignment.Center,
            ) {
                Text(name, color = DjColors.deck(d), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.width(6.dp))
        val loadedIn = state.decks.indexOfFirst { it.track?.hash == track.hash }
        Text(
            title,
            color = if (loadedIn >= 0) DjColors.deck(loadedIn) else DjColors.text,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(track.bpm?.let { "%.1f".format(it) } ?: "—", color = DjColors.dim, style = BvTheme.type.numericSmall, modifier = Modifier.width(48.dp))
        Text(track.durationSecs?.let { clock(it * 1000) } ?: "", color = DjColors.dim, style = BvTheme.type.numericSmall, modifier = Modifier.width(44.dp))
    }
}

/** Minutes and seconds. */
internal fun clock(ms: Double): String {
    val s = (ms / 1000).toLong().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Pixels per second the waves start at: some four bars at 128 BPM across the phone. */
private const val DJ_ZOOM = 100f
