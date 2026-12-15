package com.beatvault.app.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.beatvault.app.R
import com.beatvault.app.ui.common.formatBpm
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Sound
import com.beatvault.core.library.SoundQuality
import com.beatvault.core.library.Track
import java.time.Instant

/**
 * One track. The right-hand column answers "can I play this in a set?": the BPM
 * when analyzed, otherwise why there isn't one.
 *
 * A tap plays and a long press selects; once [selecting], a tap selects too.
 */
@Composable
fun BvTrackRow(
    track: Track,
    selected: Boolean,
    selecting: Boolean,
    playing: Boolean,
    onPlay: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** The one the user has come to see. */
    highlighted: Boolean = false,
) {
    val background = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        highlighted -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .semantics {
                if (selecting) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(selected)
                }
            }
            .combinedClickable(
                onClickLabel = stringResource(if (selecting) R.string.track_select else R.string.track_play),
                onLongClickLabel = stringResource(R.string.track_select),
                onLongClick = onToggle,
                onClick = if (selecting) onToggle else onPlay,
            )
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        } else if (playing) {
            Icon(
                painterResource(R.drawable.ic_playing),
                contentDescription = stringResource(R.string.track_playing),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
            Text(
                track.title ?: stringResource(R.string.track_untitled),
                style = MaterialTheme.typography.bodyLarge,
                color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified,
                // Two lines: what tells versions apart ("Extended Mix") is at the end.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.details(),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            track.quality?.let { quality ->
                var open by rememberSaveable { mutableStateOf(false) }
                BvQualityLine(quality, track.format, onClick = { open = true })
                if (open) {
                    BvQualitySheet(
                        track.title ?: stringResource(R.string.track_untitled),
                        quality,
                        track.format,
                        onDismiss = { open = false },
                    )
                }
            }
        }
        val bpm = track.bpm
        if (track.status == AnalysisStatus.Analyzed && bpm != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatBpm(bpm), style = BvTheme.type.numericLarge)
                Text(
                    stringResource(R.string.track_bpm),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            BvStatusChip(track.status)
        }
    }
}

@Composable
private fun Track.details(): String {
    val context = LocalContext.current
    return listOfNotNull(
        durationSecs?.let(::formatDuration),
        // Once measured, the quality line says it better than the file's own figures.
        listOfNotNull(format?.uppercase(), bitrate?.toString()).joinToString(" ").ifEmpty { null }
            .takeIf { quality == null },
        sizeBytes?.let { Formatter.formatShortFileSize(context, it) },
    ).joinToString(" · ")
}

internal val previewTracks = listOf(
    Track(
        "1", "Solar Drift (Extended Mix)", Instant.EPOCH, 412.0, 128.0, 320, 16_480_000, "mp3", AnalysisStatus.Analyzed,
        SoundQuality(Sound.Lossy("mp3", 128), Sound.Lossy("mp3", 320), cutoffHz = 16_812, reaches320 = false),
    ),
    Track(
        "2", "A title that is far too long to fit on one line of any phone, as YouTube titles tend to be (Original Mix)",
        Instant.EPOCH, 371.0, 127.5, 1411, 65_000_000, "flac", AnalysisStatus.Analyzed,
        SoundQuality(Sound.Lossless, Sound.Lossless, reaches320 = true, bits = 16),
    ),
    Track("3", "Recién subida", Instant.EPOCH, null, null, null, 9_100_000, "mp3", AnalysisStatus.Pending),
    Track("4", "Analizándose ahora", Instant.EPOCH, null, null, null, 9_100_000, "mp3", AnalysisStatus.Running),
    Track("5", null, Instant.EPOCH, null, null, null, null, "wav", AnalysisStatus.Failed),
)

@Preview
@Preview(fontScale = 2f)
@Composable
private fun TrackRowPreview() {
    BvTheme {
        Surface {
            Column {
                previewTracks.forEachIndexed { i, track -> BvTrackRow(track, selected = i == 1, selecting = true, playing = i == 0, onPlay = {}, onToggle = {}) }
            }
        }
    }
}
