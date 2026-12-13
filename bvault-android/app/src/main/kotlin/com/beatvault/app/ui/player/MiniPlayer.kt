package com.beatvault.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.playback.NowPlaying
import com.beatvault.app.playback.PlaybackProblem
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.ui.common.formatBpm
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvPlayPauseButton
import com.beatvault.app.ui.theme.BvTheme

/** What is playing, at the foot of every screen. Nothing at all while nothing is queued. */
@Composable
fun MiniPlayer(onOpen: () -> Unit, viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val position by viewModel.positionMs.collectAsStateWithLifecycle()
    MiniPlayer(state, position, onOpen, viewModel::onTogglePlaying, viewModel::onNext)
}

@Composable
fun MiniPlayer(
    state: PlayerState,
    positionMs: Long,
    onOpen: () -> Unit,
    onTogglePlaying: () -> Unit,
    onNext: () -> Unit,
) {
    val current = state.current ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.testTag(PlayerTags.MINI)) {
        Column {
            LinearProgressIndicator(
                progress = { current.progress(positionMs) },
                // Says nothing the full player doesn't, and would talk over the music.
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                drawStopIndicator = {},
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.player_open), onClick = onOpen)
                    .heightIn(min = BvTheme.spacing.touchTargetLarge)
                    .padding(start = BvTheme.spacing.l, end = BvTheme.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
            ) {
                Column(Modifier.weight(1f).padding(vertical = BvTheme.spacing.s)) {
                    Text(
                        current.title ?: stringResource(R.string.track_untitled),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val problem = state.problem
                    Text(
                        problem?.explanation() ?: current.summary(),
                        style = BvTheme.type.numericSmall,
                        color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BvPlayPauseButton(state.isPlaying, state.isLoading, onTogglePlaying)
                if (state.hasNext) BvIconButton(R.drawable.ic_skip_next, stringResource(R.string.player_next), onNext)
            }
        }
    }
}

@Composable
private fun NowPlaying.summary(): String = listOfNotNull(
    bpm?.let { "${formatBpm(it)} ${stringResource(R.string.track_bpm)}" },
    durationMs.takeIf { it > 0 }?.let { formatDuration(it / 1000.0) },
).joinToString(" · ")

internal fun NowPlaying.progress(positionMs: Long): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

@Composable
internal fun PlaybackProblem.explanation(): String = stringResource(
    when (this) {
        PlaybackProblem.Network -> R.string.player_problem_network
        PlaybackProblem.Gone -> R.string.player_problem_gone
        PlaybackProblem.Unplayable -> R.string.player_problem_unplayable
    },
)

object PlayerTags {
    const val MINI = "player.mini"
    const val WAVEFORM = "player.waveform"
    const val SCROLLING_WAVEFORM = "player.waveform.scrolling"
}

internal val previewPlaying = PlayerState(
    current = NowPlaying("1", "Solar Drift (Extended Mix)", 128.0, 372_000, 2, 14),
    isPlaying = true,
    hasNext = true,
)

@Preview
@Preview(fontScale = 2f)
@Composable
private fun MiniPlayerPreview() {
    BvTheme { MiniPlayer(previewPlaying, 120_000, {}, {}, {}) }
}
