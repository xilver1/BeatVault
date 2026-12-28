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
import androidx.compose.runtime.rememberUpdatedState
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
import com.beatvault.app.dj.ColorFx
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.DjInput
import com.beatvault.app.dj.PadFx
import com.beatvault.app.dj.PadMode
import com.beatvault.app.dj.Routing
import com.beatvault.app.dj.MusicalKey
import com.beatvault.app.dj.SessionRecorder
import com.beatvault.app.dj.heard
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvScrollingWaveform
import com.beatvault.app.ui.components.BvWaveform
import com.beatvault.app.ui.components.WaveJog
import com.beatvault.app.ui.components.cueColor
import com.beatvault.core.marks.Cue
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.Track
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

object DjTags {
    const val SCREEN = "dj_screen"
    const val LIBRARY = "dj_library"
    const val EXIT = "dj_exit"
    const val SOURCES = "dj_sources"
    const val QUANTIZE = "dj_quantize"
    const val COLOR_FX = "dj_color_fx"
    const val RECORD = "dj_record"
    fun pad(deck: Int, pad: Int) = "dj_pad_${deck}_$pad"
    fun modes(deck: Int) = "dj_modes_$deck"
    fun shift(deck: Int) = "dj_shift_$deck"
    fun wave(deck: Int) = "dj_wave_$deck"
    fun sync(deck: Int) = "dj_sync_$deck"
    fun platter(deck: Int) = "dj_platter_$deck"
    fun platterTab(deck: Int) = "dj_platter_tab_$deck"
    fun keyLock(deck: Int) = "dj_key_lock_$deck"
    fun key(deck: Int) = "dj_key_$deck"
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
    val onPadMode: (Int, PadMode) -> Unit = { _, _ -> },
    val onQuantize: (Boolean) -> Unit = {},
    val onColorFx: (ColorFx) -> Unit = {},
    /** Starts or stops recording the session. */
    val onRecord: () -> Unit = {},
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
            onPadMode = viewModel::onPadMode,
            onQuantize = viewModel::onQuantize,
            onColorFx = viewModel::onColorFx,
            onRecord = viewModel::onRecord,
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
        Message(state.message, state.saved?.name, actions.onMessageShown)
        // One zoom for both: so the beats of one are over the other's.
        var zoom by rememberSaveable { mutableFloatStateOf(DJ_ZOOM) }
        for (d in 0..1) {
            Wave(d, state.decks[d], panel.decks[d], { position(d) }, actions, zoom, onZoom = { zoom = it })
            Spacer(Modifier.height(2.dp))
        }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0..1) {
                    if (d == 1) Mixer(panel, state.colorFx, actions)
                    Deck(
                        d, state.decks[d], panel.decks[d], state.padModes[d], panel.ghost(DjInput.Control.Tempo, d), actions, Modifier.weight(1f),
                        otherPlaying = panel.decks[1 - d].playing,
                        keyLock = state.keyLock[d],
                        otherKey = state.decks[1 - d].key?.heard(panel.decks[1 - d].pitch, state.keyLock[1 - d]),
                    )
                }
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
        // With no controller, the screen is the controller: say so, without it sounding like a fault.
        Status(state.controller ?: stringResource(R.string.dj_screen_only), ok = state.controller != null)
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
        Record(state.recordingSince, actions.onRecord)
        Spacer(Modifier.width(8.dp))
        Chip(
            text = stringResource(R.string.dj_quantize),
            on = state.quantize,
            description = stringResource(R.string.dj_quantize_description),
            onClick = { actions.onQuantize(!state.quantize) },
            modifier = Modifier.testTag(DjTags.QUANTIZE),
        )
        Spacer(Modifier.width(8.dp))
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

/** The session's recording: a red light and the time while it records. */
@Composable
private fun Record(since: Long?, onRecord: () -> Unit) {
    val now by produceState(System.currentTimeMillis(), since) {
        while (since != null) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(250)
        }
    }
    val recording = since != null
    val description = stringResource(if (recording) R.string.dj_record_stop else R.string.dj_record_start)
    Row(
        Modifier
            .background(if (recording) DjColors.rec.copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(6.dp))
            .border(1.dp, if (recording) DjColors.rec else DjColors.line, RoundedCornerShape(6.dp))
            .semantics { contentDescription = description }
            .clickable(onClick = onRecord)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag(DjTags.RECORD),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Blinks while it records, as a recorder's light.
        val lit = !recording || (now / 500) % 2 == 0L
        Box(Modifier.size(8.dp).background(if (lit) DjColors.rec else Color.Transparent, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(
            if (recording) clock((now - since).toDouble().coerceAtLeast(0.0)) else stringResource(R.string.dj_record),
            color = if (recording) DjColors.text else DjColors.dim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The key as it sounds now, in Camelot and by name; green when it mixes with the other deck's. */
@Composable
private fun Key(deck: Int, key: MusicalKey?, other: MusicalKey?, style: androidx.compose.ui.text.TextStyle) {
    val fits = key != null && other != null && key.fits(other)
    val description = when {
        key == null -> stringResource(R.string.dj_key_unknown)
        fits -> stringResource(R.string.dj_key_fits, key.name, key.camelot)
        else -> stringResource(R.string.dj_key_description, key.name, key.camelot)
    }
    Text(
        key?.let { "${it.camelot} ${it.name}" } ?: stringResource(R.string.dj_no_key),
        color = if (fits) DjColors.play else DjColors.dim,
        style = style.copy(fontWeight = if (fits) FontWeight.Bold else FontWeight.Normal),
        modifier = Modifier.semantics { contentDescription = description }.testTag(DjTags.key(deck)),
    )
}

/** A small switch that is on or off, as rekordbox's Q. */
@Composable
private fun Chip(
    text: String,
    on: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = DjColors.deckB,
    small: Boolean = false,
) {
    Text(
        text,
        color = if (on) DjColors.background else DjColors.dim,
        fontSize = if (small) 9.sp else 11.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = if (small) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
        modifier = modifier
            .background(if (on) color else Color.Transparent, RoundedCornerShape(if (small) 4.dp else 6.dp))
            .border(1.dp, if (on) color else DjColors.line, RoundedCornerShape(if (small) 4.dp else 6.dp))
            .semantics { contentDescription = description }
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 4.dp else 8.dp, vertical = if (small) 1.dp else 5.dp),
    )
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
private fun Message(message: DjEngine.Message?, saved: String?, onShown: () -> Unit) {
    if (message == null) return
    LaunchedEffect(message) {
        kotlinx.coroutines.delay(if (message == DjEngine.Message.RecordingSaved) 6_000 else 3_000)
        onShown()
    }
    if (message == DjEngine.Message.RecordingSaved) {
        Text(
            stringResource(R.string.dj_message_recording_saved, SessionRecorder.FOLDER, saved.orEmpty()),
            color = DjColors.background,
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().background(DjColors.play, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        return
    }
    val text = when (message) {
        DjEngine.Message.RecordingSaved -> R.string.dj_message_recording_failed
        DjEngine.Message.RecordingFailed -> R.string.dj_message_recording_failed
        DjEngine.Message.DeckPlaying -> R.string.dj_message_deck_playing
        DjEngine.Message.LoadFailed -> R.string.dj_message_load_failed
        DjEngine.Message.SyncNoGrid -> R.string.dj_message_sync_no_grid
        DjEngine.Message.SyncOutOfRange -> R.string.dj_message_sync_range
        DjEngine.Message.NoGrid -> R.string.dj_message_no_grid
    }
    Text(
        stringResource(text),
        color = DjColors.background,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().background(DjColors.cue, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A deck's waveform, scrolling: a finger on it is a hand on the record. */
@Composable
private fun Wave(
    deck: Int,
    info: DjEngine.DeckInfo,
    live: DjEngine.Live,
    position: () -> Double,
    actions: DjActions,
    zoom: Float,
    onZoom: (Float) -> Unit,
) {
    val name = DjEngine.deckName(deck)
    val input by rememberUpdatedState(actions.onInput)
    val jog = remember(deck) {
        object : WaveJog {
            override fun touch(down: Boolean) = input(DjInput.Touch(deck, down))
            override fun move(ms: Double) = input(DjInput.Drag(deck, ms / 1000))
        }
    }
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    onZoom = onZoom,
                    label = stringResource(R.string.dj_wave, name),
                    value = clock(live.timeMs),
                    onScrub = {},
                    onSeek = { actions.onSeek(deck, it) },
                    modifier = Modifier.fillMaxSize().testTag(DjTags.wave(deck)),
                    smooth = false,
                    jog = jog,
                    loop = live.loop,
                    loopColor = DjColors.loop,
                    // As heard: at the same tempo, both decks' beats are the same gap apart.
                    speed = 1 + live.pitch,
                )
            }
        }
    }
}

/**
 * One deck, laid out as the DDJ-200's: Shift, Cue and Play by the pads, Sync over the tempo
 * fader on the outer edge. What the controller does shows here, and what is done here, the
 * controller's lights show.
 */
@Composable
private fun Deck(
    deck: Int,
    info: DjEngine.DeckInfo,
    live: DjEngine.Live,
    mode: PadMode,
    ghost: Float?,
    actions: DjActions,
    modifier: Modifier,
    otherPlaying: Boolean = false,
    keyLock: Boolean = true,
    otherKey: MusicalKey? = null,
) {
    val color = DjColors.deck(deck)
    val name = DjEngine.deckName(deck)
    // The screen's Shift stays on until it is used once, as a phone has no second hand free.
    var latched by rememberSaveable { mutableStateOf(false) }
    var platter by rememberSaveable { mutableStateOf(false) }
    // The tempo fader held still: it moves a tenth as much, and the tempo shows finer.
    var fine by remember { mutableStateOf(false) }
    val shift = latched || live.shift
    val shifted: (DjInput) -> Unit = {
        actions.onInput(it)
        latched = false
    }
    Column(
        modifier.fillMaxHeight().background(DjColors.panel, RoundedCornerShape(8.dp)).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TrackLine(deck, info, live, color, precise = fine, keyLock = keyLock, otherKey = otherKey, onKeyLock = { actions.onInput(DjInput.KeyLock(deck)) })
        BvWaveform(
            waveform = info.waveform,
            progress = if (live.durationMs > 0) (live.timeMs / live.durationMs).toFloat().coerceIn(0f, 1f) else 0f,
            label = stringResource(R.string.dj_overview, name),
            value = clock(live.timeMs),
            onScrub = {},
            onSeek = { f -> actions.onSeek(deck, f * live.durationMs) },
            cues = info.marks?.marks?.cues.orEmpty(),
            height = 20.dp,
        )
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (deck == 0) Tempo(deck, live, shift, ghost, actions, shifted, fine, onFine = { fine = it })
            Transport(deck, info, live, shift, onShift = { latched = !latched }, actions, shifted)
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PadModes(deck, mode, platter, onPlatter = { platter = it }, actions)
                if (platter) {
                    DjPlatter(deck, live, otherPlaying, actions.onInput, Modifier.weight(1f).fillMaxWidth().testTag(DjTags.platter(deck)))
                } else {
                    Pads(deck, info, live, mode, shift, actions, onShifted = { latched = false }, Modifier.weight(1f))
                }
            }
            if (deck == 1) Tempo(deck, live, shift, ghost, actions, shifted, fine, onFine = { fine = it })
        }
    }
}

@Composable
private fun TrackLine(
    deck: Int,
    info: DjEngine.DeckInfo,
    live: DjEngine.Live,
    color: Color,
    precise: Boolean = false,
    keyLock: Boolean = true,
    otherKey: MusicalKey? = null,
    onKeyLock: () -> Unit = {},
) {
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
            Text(
                live.bpm?.let { stringResource(if (precise) R.string.dj_bpm_fine else R.string.dj_bpm, it) } ?: stringResource(R.string.dj_no_bpm),
                color = color,
                style = if (precise) numbers.copy(fontWeight = FontWeight.Bold) else numbers,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (precise) R.string.dj_tempo_value_fine else R.string.dj_tempo_value, live.pitch * 100),
                color = if (precise) DjColors.text else DjColors.dim,
                style = numbers,
            )
            Spacer(Modifier.width(8.dp))
            Key(deck, info.key?.heard(live.pitch, keyLock), otherKey, numbers)
            Spacer(Modifier.width(4.dp))
            Chip(
                stringResource(R.string.dj_key_lock),
                on = keyLock,
                description = stringResource(if (keyLock) R.string.dj_key_lock_on else R.string.dj_key_lock_off),
                onClick = onKeyLock,
                color = color,
                small = true,
                modifier = Modifier.testTag(DjTags.keyLock(deck)),
            )
            if (live.loop != null) {
                Spacer(Modifier.width(8.dp))
                val beats = live.loopBeats
                Text(
                    when {
                        live.rolling -> stringResource(R.string.dj_rolling)
                        beats != null -> stringResource(R.string.dj_looping, beatsText(beats))
                        else -> stringResource(R.string.dj_looping_free)
                    },
                    color = DjColors.loop,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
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

/** Shift, Cue and Play, one over the other as on the controller. */
@Composable
private fun Transport(
    deck: Int,
    info: DjEngine.DeckInfo,
    live: DjEngine.Live,
    shift: Boolean,
    onShift: () -> Unit,
    actions: DjActions,
    shifted: (DjInput) -> Unit,
) {
    val loaded = info.track != null && !info.loading
    Column(Modifier.width(64.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DjButton(
            stringResource(R.string.dj_shift),
            lit = shift,
            color = DjColors.text,
            onPress = { down -> if (down) onShift() },
            modifier = Modifier.fillMaxWidth().height(30.dp).testTag(DjTags.shift(deck)),
            description = stringResource(R.string.dj_shift_description),
            fontSize = 11.sp,
        )
        DjButton(
            if (shift) stringResource(R.string.dj_to_start) else stringResource(R.string.dj_cue),
            lit = loaded && live.atCue,
            color = DjColors.cue,
            onPress = { down ->
                when {
                    shift -> if (down) shifted(DjInput.ToStart(deck))
                    else -> actions.onInput(DjInput.Cue(deck, down))
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        DjButton(
            if (live.playing) "❚❚" else "▶",
            lit = live.playing,
            color = DjColors.play,
            onPress = { down -> if (down) actions.onInput(DjInput.Play(deck)) },
            modifier = Modifier.fillMaxWidth().weight(1f),
            description = stringResource(if (live.playing) R.string.dj_pause else R.string.dj_play),
            fontSize = 16.sp,
        )
    }
}

/** Sync, the range, the tempo fader and the two bend buttons: the outer edge of a deck. */
@Composable
private fun Tempo(
    deck: Int,
    live: DjEngine.Live,
    shift: Boolean,
    ghost: Float?,
    actions: DjActions,
    shifted: (DjInput) -> Unit,
    fine: Boolean = false,
    onFine: (Boolean) -> Unit = {},
) {
    val color = DjColors.deck(deck)
    val rangeLabel = stringResource(R.string.dj_tempo_range_description)
    // Where the ear put this deck off the other's grid, while synced.
    val offset = live.offsetMs.roundToInt()
    Column(Modifier.width(48.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        DjButton(
            if (shift) stringResource(R.string.dj_range) else stringResource(R.string.dj_sync),
            lit = live.synced,
            color = color,
            onPress = { down ->
                if (down) if (shift) shifted(DjInput.TempoRange(deck)) else actions.onInput(DjInput.Sync(deck))
            },
            modifier = Modifier.fillMaxWidth().height(30.dp).testTag(DjTags.sync(deck)),
            description = if (offset != 0) stringResource(R.string.dj_sync_offset_description, offset) else stringResource(R.string.dj_sync),
            sub = if (offset != 0 && !shift) stringResource(R.string.dj_sync_offset, offset) else null,
            fontSize = 11.sp,
        )
        Text(
            when {
                fine -> stringResource(R.string.dj_tempo_fine)
                live.range >= 1.0 -> stringResource(R.string.dj_tempo_wide)
                else -> stringResource(R.string.dj_tempo_range, (live.range * 100).roundToInt())
            },
            color = if (fine) color else DjColors.dim,
            fontSize = 10.sp,
            fontWeight = if (fine) FontWeight.Bold else null,
            modifier = Modifier
                .clickable(onClickLabel = rangeLabel) { actions.onInput(DjInput.TempoRange(deck)) }
                .padding(vertical = 1.dp),
        )
        DjFader(
            value = DjEngine.faderOf(live.pitch / live.range),
            onValue = { actions.onLevel(DjInput.Control.Tempo, deck, it) },
            label = stringResource(R.string.dj_tempo),
            color = color,
            modifier = Modifier.width(30.dp).weight(1f),
            rest = 0.5f,
            inverted = true,
            ghost = ghost,
            fine = FINE_TEMPO,
            onFine = onFine,
            // Beside the fader, towards the middle of the screen.
            fineBubble = { DjFineTempo(live.pitch, live.bpm, color) },
            bubbleAfter = deck == 0,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((direction, text, description) in listOf(
                Triple(-1, "‹", R.string.dj_bend_down),
                Triple(1, "›", R.string.dj_bend_up),
            )) {
                DjButton(
                    text,
                    lit = false,
                    color = color,
                    onPress = { down -> actions.onInput(DjInput.Bend(deck, direction, down)) },
                    modifier = Modifier.width(23.dp).height(26.dp),
                    description = stringResource(description),
                    fontSize = 15.sp,
                )
            }
        }
    }
}

/**
 * Which of the four things the pads do: chosen here, and the controller's pads follow. The
 * fifth tab puts a platter where the pads are, for a screen with no controller's to hand; the
 * controller's pads keep the mode they had.
 */
@Composable
private fun PadModes(deck: Int, mode: PadMode, platter: Boolean, onPlatter: (Boolean) -> Unit, actions: DjActions) {
    Row(Modifier.fillMaxWidth().height(24.dp).testTag(DjTags.modes(deck)), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (option in PadMode.entries) {
            val name = stringResource(modeName(option))
            ModeTab(
                name,
                stringResource(R.string.dj_mode_description, DjEngine.deckName(deck), name),
                on = !platter && option == mode,
                tint = modeColor(option, deck),
            ) {
                actions.onPadMode(deck, option)
                onPlatter(false)
            }
        }
        ModeTab(
            stringResource(R.string.dj_mode_platter),
            stringResource(R.string.dj_mode_platter_description, DjEngine.deckName(deck)),
            on = platter,
            tint = DjColors.deck(deck),
            modifier = Modifier.testTag(DjTags.platterTab(deck)),
        ) { onPlatter(true) }
    }
}

@Composable
private fun RowScope.ModeTab(name: String, description: String, on: Boolean, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .weight(1f)
            .fillMaxHeight()
            .background(if (on) tint.copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(5.dp))
            .border(1.dp, if (on) tint else DjColors.line, RoundedCornerShape(5.dp))
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.uppercase(), color = if (on) tint else DjColors.dim, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The eight pads, in two rows of four as on the controller. */
@Composable
private fun Pads(
    deck: Int,
    info: DjEngine.DeckInfo,
    live: DjEngine.Live,
    mode: PadMode,
    shift: Boolean,
    actions: DjActions,
    onShifted: () -> Unit,
    modifier: Modifier,
) {
    val cues = info.marks?.marks
    val tint = modeColor(mode, deck)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in 0..1) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (column in 0..3) {
                    val p = row * 4 + column
                    val held = (live.held and (1 shl p)) != 0
                    val face = padFace(mode, p, cues?.cue(p + 1), live, shift, tint)
                    DjButton(
                        face.text,
                        lit = held || face.lit,
                        color = face.color,
                        onPress = { down ->
                            actions.onInput(DjInput.Pad(deck, p, shift = shift, down = down))
                            if (!down && shift) onShifted()
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(DjTags.pad(deck, p)),
                        description = face.description,
                        sub = face.sub,
                        solid = mode == PadMode.HotCue && face.lit,
                        tinted = face.tinted,
                    )
                }
            }
        }
    }
}

private data class PadFace(
    val text: String,
    val description: String,
    val color: Color,
    val lit: Boolean = false,
    val tinted: Boolean = false,
    val sub: String? = null,
)

@Composable
private fun padFace(mode: PadMode, p: Int, cue: Cue?, live: DjEngine.Live, shift: Boolean, tint: Color): PadFace = when (mode) {
    PadMode.HotCue -> {
        val letter = Cue.letterOf(p + 1).toString()
        if (cue != null) {
            val color = cueColor(cue.color, BvTheme.colors.cue)
            PadFace(
                letter,
                stringResource(if (shift) R.string.dj_pad_delete else R.string.dj_pad, letter),
                color,
                tinted = true,
                sub = if (shift) stringResource(R.string.dj_delete) else cue.name.takeIf { it.isNotBlank() },
            )
        } else {
            PadFace(letter, stringResource(R.string.dj_pad_empty, letter), tint)
        }
    }
    PadMode.Loop -> {
        val beats = DjEngine.LOOP_BEATS[p]
        val text = beatsText(beats)
        PadFace(
            text,
            stringResource(if (shift) R.string.dj_roll_pad else R.string.dj_loop_pad, text),
            tint,
            lit = live.loopBeats == beats,
            sub = if (shift) stringResource(R.string.dj_roll) else null,
        )
    }
    PadMode.Jump -> {
        val beats = DjEngine.JUMP_BEATS[p]
        val text = beatsText(abs(beats))
        PadFace(
            if (beats < 0) "◀ $text" else "$text ▶",
            stringResource(if (beats < 0) R.string.dj_jump_back else R.string.dj_jump_on, text),
            tint,
        )
    }
    PadMode.Fx -> {
        val fx = PadFx.entries[p]
        val name = stringResource(fxName(fx))
        PadFace(name, stringResource(R.string.dj_fx_pad, name), tint, sub = fxBeats(fx))
    }
}

private fun fxName(fx: PadFx) = when (fx) {
    PadFx.EchoHalf, PadFx.Echo -> R.string.dj_fx_echo
    PadFx.Reverb -> R.string.dj_fx_reverb
    PadFx.Flanger -> R.string.dj_fx_flanger
    PadFx.Trans -> R.string.dj_fx_trans
    PadFx.Crush -> R.string.dj_fx_crush
    PadFx.Roll -> R.string.dj_fx_roll
    PadFx.Brake -> R.string.dj_fx_brake
}

/** The beats an effect goes by, as rekordbox writes them under its name. */
private fun fxBeats(fx: PadFx): String? = when (fx) {
    PadFx.EchoHalf, PadFx.Echo, PadFx.Trans, PadFx.Roll -> beatsText(fx.beats)
    else -> null
}

private fun modeName(mode: PadMode) = when (mode) {
    PadMode.HotCue -> R.string.dj_mode_hot_cue
    PadMode.Loop -> R.string.dj_mode_loop
    PadMode.Jump -> R.string.dj_mode_jump
    PadMode.Fx -> R.string.dj_mode_fx
}

private fun modeColor(mode: PadMode, deck: Int) = when (mode) {
    PadMode.HotCue -> DjColors.deck(deck)
    PadMode.Loop -> DjColors.loop
    PadMode.Jump -> DjColors.jump
    PadMode.Fx -> DjColors.deck(deck)
}

/** ¼, ½, 1, 2… as on the players. */
internal fun beatsText(beats: Double): String = when (beats) {
    0.25 -> "¼"
    0.5 -> "½"
    0.125 -> "⅛"
    else -> if (beats == floor(beats)) "%d".format(beats.toLong()) else "%.2f".format(beats)
}

/**
 * The mixer, as the DDJ-200's: three bands and the CFX knob over each fader, the headphone
 * cues, the crossfader. What the CFX knobs do is chosen at the top, as in rekordbox.
 */
@Composable
private fun RowScope.Mixer(panel: DjPanel, colorFx: ColorFx, actions: DjActions) {
    Column(
        Modifier.width(200.dp).fillMaxHeight().background(DjColors.panel, RoundedCornerShape(8.dp)).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ColorFxChoice(colorFx, actions.onColorFx)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in 0..1) {
                val color = DjColors.deck(d)
                val knobs = @Composable {
                    Column(verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight()) {
                        DjKnob(panel.high[d], { actions.onLevel(DjInput.Control.High, d, it) }, stringResource(R.string.dj_high), color, size = 23.dp, ghost = panel.ghost(DjInput.Control.High, d))
                        DjKnob(panel.mid[d], { actions.onLevel(DjInput.Control.Mid, d, it) }, stringResource(R.string.dj_mid), color, size = 23.dp, ghost = panel.ghost(DjInput.Control.Mid, d))
                        DjKnob(panel.low[d], { actions.onLevel(DjInput.Control.Low, d, it) }, stringResource(R.string.dj_low), color, size = 23.dp, ghost = panel.ghost(DjInput.Control.Low, d))
                        DjKnob(panel.filter[d], { actions.onLevel(DjInput.Control.Filter, d, it) }, stringResource(colorName(colorFx)), DjColors.text, size = 23.dp, ghost = panel.ghost(DjInput.Control.Filter, d))
                    }
                }
                val fader = @Composable {
                    DjFader(
                        panel.volume[d],
                        { actions.onLevel(DjInput.Control.Volume, d, it) },
                        stringResource(R.string.dj_volume) + " " + DjEngine.deckName(d),
                        color,
                        Modifier.width(28.dp).fillMaxHeight(),
                        ghost = panel.ghost(DjInput.Control.Volume, d),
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
        Row(Modifier.fillMaxWidth().height(26.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HeadphonesCue(0, panel, actions, Modifier.weight(1f))
            DjButton(
                stringResource(R.string.dj_master_cue),
                lit = panel.headphonesMaster,
                color = DjColors.cue,
                onPress = { down -> if (down) actions.onInput(DjInput.HeadphonesMaster) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                description = stringResource(R.string.dj_master_cue_description),
                fontSize = 10.sp,
            )
            HeadphonesCue(1, panel, actions, Modifier.weight(1f))
        }
        DjFader(
            panel.crossfader,
            { actions.onLevel(DjInput.Control.Crossfader, 0, it) },
            stringResource(R.string.dj_crossfader),
            DjColors.text,
            Modifier.fillMaxWidth().height(26.dp),
            horizontal = true,
            ghost = panel.ghost(DjInput.Control.Crossfader, 0),
        )
    }
}

@Composable
private fun HeadphonesCue(deck: Int, panel: DjPanel, actions: DjActions, modifier: Modifier) {
    DjButton(
        stringResource(R.string.dj_headphones_short, DjEngine.deckName(deck)),
        lit = panel.decks[deck].headphones,
        color = DjColors.cue,
        onPress = { down -> if (down) actions.onInput(DjInput.HeadphonesCue(deck)) },
        modifier = modifier.fillMaxHeight(),
        description = stringResource(R.string.dj_headphones_description, DjEngine.deckName(deck)),
        fontSize = 10.sp,
    )
}

@Composable
private fun ColorFxChoice(colorFx: ColorFx, onColorFx: (ColorFx) -> Unit) {
    val description = stringResource(R.string.dj_color_description)
    Row(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .border(1.dp, DjColors.line, RoundedCornerShape(5.dp))
            .semantics { contentDescription = description }
            .testTag(DjTags.COLOR_FX),
    ) {
        for (option in ColorFx.entries) {
            val on = option == colorFx
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (on) DjColors.text else Color.Transparent, RoundedCornerShape(5.dp))
                    .clickable { onColorFx(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(colorName(option)), color = if (on) DjColors.background else DjColors.dim, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

private fun colorName(fx: ColorFx) = when (fx) {
    ColorFx.Filter -> R.string.dj_filter
    ColorFx.Echo -> R.string.dj_color_echo
    ColorFx.Space -> R.string.dj_color_space
    ColorFx.Crush -> R.string.dj_color_crush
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

/** Whole seconds gone by, as a player counts them: 0:59 until the minute is up. */
internal fun clock(ms: Double): String = formatDuration(floor(ms / 1000).coerceAtLeast(0.0))

/** Pixels per second the waves start at: some four bars at 128 BPM across the phone. */
private const val DJ_ZOOM = 100f
