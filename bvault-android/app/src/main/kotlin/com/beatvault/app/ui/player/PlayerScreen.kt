package com.beatvault.app.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.playback.NowPlaying
import com.beatvault.app.playback.PlaybackProblem
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.RepeatMode
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatBpm
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvPlayPauseButton
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvWaveform
import com.beatvault.app.ui.components.previewWaveform
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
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
)

@Composable
fun PlayerRoute(onClose: () -> Unit, viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val position by viewModel.positionMs.collectAsStateWithLifecycle()
    val waveform by viewModel.waveform.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    PlayerScreen(
        state = state,
        positionMs = position,
        waveform = waveform,
        playlists = playlists,
        actions = remember(viewModel, onClose) {
            PlayerActions(
                onClose = onClose,
                onTogglePlaying = viewModel::onTogglePlaying,
                onNext = viewModel::onNext,
                onPrevious = viewModel::onPrevious,
                onSeek = viewModel::onSeek,
                onToggleShuffle = viewModel::onToggleShuffle,
                onCycleRepeat = viewModel::onCycleRepeat,
                onAddTo = viewModel::onAddTo,
            )
        },
        snackbar = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerState,
    positionMs: Long,
    waveform: Waveform?,
    playlists: List<Playlist>,
    actions: PlayerActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val current = state.current
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (current != null) {
                        Text(
                            stringResource(R.string.player_queue, current.index + 1, current.queueSize),
                            style = BvTheme.type.numeric,
                        )
                    }
                },
                navigationIcon = {
                    BvIconButton(R.drawable.ic_expand_more, stringResource(R.string.player_close), actions.onClose)
                },
                actions = {
                    BvIconButton(R.drawable.ic_playlist_add, stringResource(R.string.action_add_to_playlist)) {
                        choosingPlaylist = true
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Null for a moment after reopening the app, while it finds the player again.
        if (current == null) return@Scaffold
        // Where the finger is. Dropped with the track, in case it changes mid-gesture.
        var scrubbing by remember(current.hash) { mutableStateOf<Float?>(null) }
        // The player takes a moment to obey; meanwhile, don't jump back.
        var sought by remember(current.hash) { mutableStateOf<Float?>(null) }
        LaunchedEffect(positionMs, state) { sought = null }
        val progress = scrubbing ?: sought ?: current.progress(positionMs)
        BoxWithConstraints(Modifier.padding(padding)) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    // Spread over the screen, or scrolling if it doesn't fit (large text, landscape).
                    .heightIn(min = maxHeight)
                    .padding(horizontal = BvTheme.spacing.xl, vertical = BvTheme.spacing.l),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Description(current, state.problem)
                Position(current, waveform, progress, onScrub = { scrubbing = it }) {
                    sought = it
                    actions.onSeek(it)
                }
                Controls(state, actions)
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

/** What it is, the BPM first: that is what decides whether it fits the set. */
@Composable
private fun Description(track: NowPlaying, problem: PlaybackProblem?) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        track.bpm?.let { bpm ->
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
        if (problem != null) {
            Text(problem.explanation(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Position(
    track: NowPlaying,
    waveform: Waveform?,
    progress: Float,
    onScrub: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
) {
    val at = formatDuration(progress * track.durationMs / 1000.0)
    val total = formatDuration(track.durationMs / 1000.0)
    Column(Modifier.padding(vertical = BvTheme.spacing.xl), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
        BvWaveform(
            waveform = waveform,
            progress = progress,
            label = stringResource(R.string.player_position),
            value = stringResource(R.string.player_position_of, at, total),
            onScrub = onScrub,
            onSeek = onSeek,
            modifier = Modifier.testTag(PlayerTags.WAVEFORM),
        )
        Row {
            Text(at, style = BvTheme.type.numericLarge)
            Spacer(Modifier.weight(1f))
            Text(total, style = BvTheme.type.numericLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
@Composable
private fun PlayerPreview() {
    BvTheme { PlayerScreen(previewPlaying, 150_000, previewWaveform, emptyList(), PlayerActions()) }
}
