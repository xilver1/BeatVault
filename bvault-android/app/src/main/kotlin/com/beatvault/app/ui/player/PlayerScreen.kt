package com.beatvault.app.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.playback.NowPlaying
import com.beatvault.app.playback.PlaybackProblem
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.RepeatMode
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatBpm
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.common.formatPosition
import com.beatvault.app.ui.common.formatTempo
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvPlayPauseButton
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvScrollingWaveform
import com.beatvault.app.ui.components.BvWaveform
import com.beatvault.app.ui.components.DEFAULT_WAVE_ZOOM
import com.beatvault.app.ui.components.NARROW_WAVE_ZOOM
import com.beatvault.app.ui.components.WaveZoom
import com.beatvault.app.ui.components.previewWaveform
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.TrackMarks
import com.beatvault.core.player.Waveform

/** What the player screen can ask for. */
class PlayerActions(
    val onClose: () -> Unit = {},
    val onTogglePlaying: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onSeek: (Float) -> Unit = {},
    val onToggleShuffle: () -> Unit = {},
    val onCycleRepeat: () -> Unit = {},
    val onAddTo: (String) -> Unit = {},
    val onRotate: () -> Unit = {},
)

@Composable
fun PlayerRoute(onClose: () -> Unit, viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val position by viewModel.positionMs.collectAsStateWithLifecycle()
    val waveform by viewModel.waveform.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    val snap by viewModel.snap.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val rotate = rememberRotation()
    val snackbar = remember { SnackbarHostState() }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    PlayerScreen(
        state = state,
        positionMs = position,
        waveform = waveform,
        playlists = playlists,
        marks = MarksState(marks, snap, canUndo),
        marksActions = remember(viewModel) {
            MarksActions(
                position = viewModel::markTime,
                onSeekTo = viewModel::onSeekTo,
                onScrub = viewModel::onScrub,
                onWaveShown = viewModel::onWaveShown,
                onWaveVisible = viewModel::onWaveVisible,
                onJump = viewModel::onJump,
                onToggleSnap = viewModel::onToggleSnap,
                onUndo = viewModel::onUndo,
                onCue = viewModel::onCue,
                onMoveCueHere = viewModel::onMoveCueHere,
                onChangeCue = viewModel::onChangeCue,
                onDeleteCue = viewModel::onDeleteCue,
                onDownbeatHere = viewModel::onDownbeatHere,
                onDownbeatAlsoHere = viewModel::onDownbeatAlsoHere,
                onShiftGrid = viewModel::onShiftGrid,
                onTempo = viewModel::onTempo,
                onMultiplyTempo = viewModel::onMultiplyTempo,
                onTapTempo = { viewModel.onTapTempo() },
                onResetGrid = viewModel::onResetGrid,
            )
        },
        actions = remember(viewModel, onClose, rotate) {
            PlayerActions(
                onClose = onClose,
                onTogglePlaying = viewModel::onTogglePlaying,
                onNext = viewModel::onNext,
                onPrevious = viewModel::onPrevious,
                onSeek = viewModel::onSeek,
                onToggleShuffle = viewModel::onToggleShuffle,
                onCycleRepeat = viewModel::onCycleRepeat,
                onAddTo = viewModel::onAddTo,
                onRotate = rotate,
            )
        },
        snackbar = snackbar,
    )
}

/** Lies the screen down or stands it up, whatever the phone's settings say, while the player is open. */
@Composable
private fun rememberRotation(): () -> Unit {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        onDispose {
            // Turning it creates the screen again; that isn't leaving.
            if (activity?.isChangingConfigurations == false) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    val landscape = isLandscape()
    return remember(activity, landscape) {
        {
            activity?.requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }
}

@Composable
private fun isLandscape() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
fun PlayerScreen(
    state: PlayerState,
    positionMs: Long,
    waveform: Waveform?,
    playlists: List<Playlist>,
    actions: PlayerActions,
    marks: MarksState = MarksState(),
    marksActions: MarksActions = MarksActions(),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val current = state.current
    val landscape = isLandscape()
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    // Nobody lays the phone down to see less.
    var chosenView by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val scrolling = chosenView ?: landscape
    val onAdd = { choosingPlaylist = true }
    Scaffold(
        topBar = { if (!landscape) PlayerTopBar(current, actions, onAdd) },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        // Null for a moment after reopening the app, while it finds the player again.
        if (current == null) return@Scaffold
        // Where the finger is. Dropped with the track, in case it changes mid-gesture.
        var scrubbing by remember(current.hash) { mutableStateOf<Float?>(null) }
        // The player takes a moment to obey; meanwhile, don't jump back.
        var sought by remember(current.hash) { mutableStateOf<Float?>(null) }
        LaunchedEffect(positionMs, state) { sought = null }
        LaunchedEffect(scrolling, current.hash, positionMs) { if (scrolling) marksActions.onWaveShown() }
        // Not with the screen off.
        LifecycleStartEffect(scrolling, marksActions) {
            marksActions.onWaveVisible(scrolling)
            onStopOrDispose { marksActions.onWaveVisible(false) }
        }
        // Turning the phone, or leaving, with the finger still on it.
        DisposableEffect(current.hash, marksActions) { onDispose { marksActions.onScrub(null, true) } }
        val wave = WaveState(
            track = current,
            isPlaying = state.isPlaying,
            waveform = waveform,
            progress = scrubbing ?: sought ?: current.progress(positionMs),
            marks = marks.track ?: TrackMarks(),
            scrubbing = { scrubbing },
            playerPosition = marksActions.position,
            onScrub = { at, exact ->
                scrubbing = at
                marksActions.onScrub(at?.let { it * current.durationMs.toDouble() + (marks.track?.playerLagMs ?: 0.0) }, exact)
            },
            onSeek = {
                sought = it
                actions.onSeek(it)
            },
            onSeekTo = { timeMs, progress ->
                sought = progress
                marksActions.onSeekTo(timeMs)
            },
        )
        val viewSwitch = @Composable { ViewSwitch(scrolling) { chosenView = it } }
        BoxWithConstraints(Modifier.padding(padding)) {
            val height = maxHeight
            val page = Modifier.verticalScroll(rememberScrollState())
            when {
                landscape -> Column(
                    // Never squashed: with large text or a very low screen, it scrolls.
                    page.height(height.coerceAtLeast(LANDSCAPE_MIN_HEIGHT * LocalDensity.current.fontScale.coerceAtLeast(1f)))
                        .padding(horizontal = BvTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
                ) {
                    WorkbenchLandscape(state, wave, scrolling, viewSwitch, marks, actions, marksActions, onAdd)
                }
                scrolling -> Column(
                    page.padding(vertical = BvTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
                ) {
                    Workbench(state, wave, viewSwitch, marks, actions, marksActions)
                }
                else -> Column(
                    modifier = page
                        // Spread over the screen, or scrolling if it doesn't fit (large text).
                        .heightIn(min = height)
                        .padding(horizontal = BvTheme.spacing.xl, vertical = BvTheme.spacing.s),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    viewSwitch()
                    Description(current, wave.bpm, state.problem)
                    Column(Modifier.padding(vertical = BvTheme.spacing.xl), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                        WholeTrack(wave, Modifier.testTag(PlayerTags.WAVEFORM), height = BvTheme.spacing.waveformLines, lines = WHOLE_TRACK_LINES)
                        Times(wave)
                    }
                    Controls(state, actions)
                }
            }
        }
    }
    if (choosingPlaylist) {
        val addTo = { name: String ->
            choosingPlaylist = false
            actions.onAddTo(name)
        }
        BvPlaylistSheet(
            title = stringResource(R.string.action_add_to_playlist),
            playlists = playlists,
            onChoose = { addTo(it.name) },
            onCreate = addTo,
            onDismiss = { choosingPlaylist = false },
        )
    }
}

private val LANDSCAPE_MIN_HEIGHT = 320.dp
private const val WHOLE_TRACK_LINES = 4

/** The music and where it is, for whatever draws its waveform. */
private class WaveState(
    val track: NowPlaying,
    val isPlaying: Boolean,
    val waveform: Waveform?,
    /** From 0 to 1: the finger's, if there is one. */
    val progress: Float,
    val marks: TrackMarks,
    private val scrubbing: () -> Float?,
    private val playerPosition: () -> Double,
    val onScrub: (Float?, exact: Boolean) -> Unit,
    val onSeek: (Float) -> Unit,
    private val onSeekTo: (Double, Float) -> Unit,
) {
    // Those of the marks, which aren't quite the player's.
    val timeMs: Double get() = timeAt(progress)
    private fun timeAt(progress: Float) = progress * track.durationMs.toDouble() + marks.playerLagMs
    private fun progressAt(timeMs: Double) =
        if (track.durationMs > 0) ((timeMs - marks.playerLagMs) / track.durationMs).toFloat().coerceIn(0f, 1f) else 0f

    /** As of right now, and not of the last time the screen was drawn. */
    val position: () -> Double = { scrubbing()?.let(::timeAt) ?: playerPosition() }
    fun scrubTo(timeMs: Double?) = onScrub(timeMs?.let(::progressAt), true)
    fun seekTo(timeMs: Double) = onSeekTo(timeMs, progressAt(timeMs))

    val bpm: Double? get() = marks.grid?.bpm ?: track.bpm
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerTopBar(current: NowPlaying?, actions: PlayerActions, onAdd: () -> Unit) = TopAppBar(
    title = { if (current != null) QueuePlace(current) },
    navigationIcon = { BvIconButton(R.drawable.ic_expand_more, stringResource(R.string.player_close), actions.onClose) },
    actions = {
        BvIconButton(R.drawable.ic_rotate, stringResource(R.string.player_rotate), actions.onRotate)
        BvIconButton(R.drawable.ic_playlist_add, stringResource(R.string.action_add_to_playlist), onAdd)
    },
)

@Composable
private fun QueuePlace(current: NowPlaying) =
    Text(stringResource(R.string.player_queue, current.index + 1, current.queueSize), style = BvTheme.type.numeric)

/** The whole track, or the part that sounds. */
@Composable
private fun ViewSwitch(scrolling: Boolean, onChoose: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow {
        listOf(R.string.wave_whole, R.string.wave_scrolling).forEachIndexed { i, label ->
            SegmentedButton(
                selected = scrolling == (i == 1),
                onClick = { onChoose(i == 1) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

// ---- where cue points and the beat grid are worked on

@Composable
private fun Workbench(
    state: PlayerState,
    wave: WaveState,
    viewSwitch: @Composable () -> Unit,
    marks: MarksState,
    actions: PlayerActions,
    marksActions: MarksActions,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(NARROW_WAVE_ZOOM) }
    Column(Modifier.padding(horizontal = BvTheme.spacing.l), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        viewSwitch()
        Title(wave)
        Problem(state.problem)
        WholeTrack(wave, height = BvTheme.spacing.xxl)
    }
    // From edge to edge: here width is what there is least of.
    ScrollingTrack(wave, zoom, { zoom = it }, Modifier.height(BvTheme.spacing.waveform))
    Column(Modifier.padding(horizontal = BvTheme.spacing.l), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Place(wave, Modifier.weight(1f))
            ZoomButtons(zoom) { zoom = it }
        }
        Transport(state, actions, marksActions, Modifier.fillMaxWidth())
        MarkEditor(marks, marksActions, columns = Cue.SLOTS / 2)
    }
}

@Composable
private fun ColumnScope.WorkbenchLandscape(
    state: PlayerState,
    wave: WaveState,
    scrolling: Boolean,
    viewSwitch: @Composable () -> Unit,
    marks: MarksState,
    actions: PlayerActions,
    marksActions: MarksActions,
    onAdd: () -> Unit,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(DEFAULT_WAVE_ZOOM) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        BvIconButton(R.drawable.ic_expand_more, stringResource(R.string.player_close), actions.onClose)
        Title(wave, Modifier.weight(1f))
        if (scrolling) ZoomButtons(zoom) { zoom = it }
        viewSwitch()
        BvIconButton(R.drawable.ic_rotate, stringResource(R.string.player_rotate), actions.onRotate)
        BvIconButton(R.drawable.ic_playlist_add, stringResource(R.string.action_add_to_playlist), onAdd)
    }
    Problem(state.problem)
    if (scrolling) {
        WholeTrack(wave, height = BvTheme.spacing.xxl)
        ScrollingTrack(wave, zoom, { zoom = it }, Modifier.weight(1f))
    } else {
        BoxWithConstraints(Modifier.weight(1f)) { WholeTrack(wave, Modifier.testTag(PlayerTags.WAVEFORM), height = maxHeight) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        Column(Modifier.width(IntrinsicSize.Max)) {
            Place(wave)
            Transport(state, actions, marksActions)
        }
        MarkEditor(marks, marksActions, columns = Cue.SLOTS, Modifier.weight(1f))
    }
}

@Composable
private fun WholeTrack(wave: WaveState, modifier: Modifier = Modifier, height: Dp, lines: Int = 1) = BvWaveform(
    waveform = wave.waveform,
    progress = wave.progress,
    label = stringResource(R.string.player_position),
    value = timeOf(wave),
    onScrub = { wave.onScrub(it, false) },
    onSeek = wave.onSeek,
    modifier = modifier,
    cues = wave.marks.marks.cues,
    height = height,
    lines = lines,
)

@Composable
private fun ScrollingTrack(wave: WaveState, zoom: Float, onZoom: (Float) -> Unit, modifier: Modifier) {
    // Another track is another wave: nothing of the last gesture stays.
    key(wave.track.hash) {
        BvScrollingWaveform(
            waveform = wave.waveform,
            grid = wave.marks.grid,
            cues = wave.marks.marks.cues,
            durationMs = wave.track.durationMs.toDouble(),
            position = wave.position,
            playing = wave.isPlaying,
            restingAt = wave.timeMs,
            zoom = zoom,
            onZoom = onZoom,
            label = stringResource(R.string.wave_scrolling),
            value = timeOf(wave),
            onScrub = wave::scrubTo,
            onSeek = wave::seekTo,
            modifier = modifier.testTag(PlayerTags.SCROLLING_WAVEFORM),
        )
    }
}

@Composable
private fun timeOf(wave: WaveState) = stringResource(
    R.string.player_position_of,
    formatDuration(wave.timeMs / 1000),
    formatDuration(wave.track.durationMs / 1000.0),
)

/** In one line: here it is the waveform that matters. */
@Composable
private fun Title(wave: WaveState, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
        wave.bpm?.let { Text(formatTempo(it), style = BvTheme.type.numericLarge, modifier = Modifier.alignByBaseline()) }
        Text(
            wave.track.title ?: stringResource(R.string.track_untitled),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/** The time, and the bar and beat as DJ software counts them. */
@Composable
private fun Place(wave: WaveState, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        Text(formatPosition(wave.timeMs), style = BvTheme.type.numericLarge, modifier = Modifier.alignByBaseline())
        wave.marks.grid?.let {
            val (bar, beat) = it.place(wave.timeMs)
            Text(
                stringResource(R.string.player_place, bar, beat),
                style = BvTheme.type.numeric,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

@Composable
private fun ZoomButtons(zoom: Float, onZoom: (Float) -> Unit) {
    Row {
        ZoomButton(R.drawable.ic_zoom_out, R.string.wave_zoom_out, zoom > WaveZoom.start) {
            onZoom((zoom / ZOOM_STEP).coerceAtLeast(WaveZoom.start))
        }
        ZoomButton(R.drawable.ic_add, R.string.wave_zoom_in, zoom < WaveZoom.endInclusive) {
            onZoom((zoom * ZOOM_STEP).coerceAtMost(WaveZoom.endInclusive))
        }
    }
}

private const val ZOOM_STEP = 1.6f

@Composable
private fun ZoomButton(@DrawableRes icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(BvTheme.spacing.touchTarget), enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

/** Play, and back and forth by beats and bars. */
@Composable
private fun Transport(state: PlayerState, actions: PlayerActions, marksActions: MarksActions, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        BvIconButton(R.drawable.ic_bar_back, stringResource(R.string.player_bar_back)) { marksActions.onJump(-Grid.BAR) }
        BvIconButton(R.drawable.ic_beat_back, stringResource(R.string.player_beat_back)) { marksActions.onJump(-1) }
        BvPlayPauseButton(state.isPlaying, state.isLoading, actions.onTogglePlaying)
        BvIconButton(R.drawable.ic_beat_forward, stringResource(R.string.player_beat_forward)) { marksActions.onJump(1) }
        BvIconButton(R.drawable.ic_bar_forward, stringResource(R.string.player_bar_forward)) { marksActions.onJump(Grid.BAR) }
    }
}

// ---- listening

/** What it is, the BPM first: that is what decides whether it fits the set. */
@Composable
private fun Description(track: NowPlaying, bpm: Double?, problem: PlaybackProblem?) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        bpm?.let { bpm ->
            Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                Text(formatBpm(bpm), style = BvTheme.type.numericDisplay, modifier = Modifier.alignByBaseline())
                Text(
                    stringResource(R.string.track_bpm),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        Text(
            track.title ?: stringResource(R.string.track_untitled),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        Problem(problem)
    }
}

@Composable
private fun Problem(problem: PlaybackProblem?) {
    if (problem == null) return
    Text(problem.explanation(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Times(wave: WaveState) {
    Row {
        Text(formatDuration(wave.timeMs / 1000), style = BvTheme.type.numericLarge)
        Spacer(Modifier.weight(1f))
        Text(
            formatDuration(wave.track.durationMs / 1000.0),
            style = BvTheme.type.numericLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Controls(state: PlayerState, actions: PlayerActions) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeButton(
            icon = R.drawable.ic_shuffle,
            label = stringResource(R.string.player_shuffle),
            on = state.shuffle,
            value = stringResource(if (state.shuffle) R.string.player_on else R.string.player_off),
            onClick = actions.onToggleShuffle,
        )
        SkipButton(R.drawable.ic_skip_previous, stringResource(R.string.player_previous), true, actions.onPrevious)
        BvPlayPauseButton(state.isPlaying, state.isLoading, actions.onTogglePlaying, large = true)
        SkipButton(R.drawable.ic_skip_next, stringResource(R.string.player_next), state.hasNext, actions.onNext)
        ModeButton(
            icon = if (state.repeat == RepeatMode.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            label = stringResource(R.string.player_repeat),
            on = state.repeat != RepeatMode.Off,
            value = stringResource(
                when (state.repeat) {
                    RepeatMode.Off -> R.string.player_off
                    RepeatMode.All -> R.string.player_repeat_all
                    RepeatMode.One -> R.string.player_repeat_one
                },
            ),
            onClick = actions.onCycleRepeat,
        )
    }
}

@Composable
private fun SkipButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(BvTheme.spacing.touchTargetLarge), enabled = enabled) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(BvTheme.spacing.xxl))
    }
}

/** On is a filled background as well as a colour. */
@Composable
private fun ModeButton(@DrawableRes icon: Int, label: String, on: Boolean, value: String, onClick: () -> Unit) {
    val colors = if (on) {
        IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else {
        IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    IconButton(onClick, Modifier.size(BvTheme.spacing.touchTarget).semantics { stateDescription = value }, colors = colors) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

@Preview
@Preview(fontScale = 2f)
@Preview(widthDp = 800, heightDp = 360)
@Composable
private fun PlayerPreview() {
    BvTheme { PlayerScreen(previewPlaying, 39_000, previewWaveform, emptyList(), PlayerActions(), previewMarks) }
}
