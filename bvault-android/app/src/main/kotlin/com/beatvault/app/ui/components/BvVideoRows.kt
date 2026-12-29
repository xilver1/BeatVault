package com.beatvault.app.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import coil3.compose.AsyncImage
import com.beatvault.app.R
import com.beatvault.app.ui.common.formatDay
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadProblem
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.isSpotify
import java.time.Instant

/** What the user already did with a video. */
enum class VideoStatus { New, Downloading, Owned }

/** A search result. Only a [VideoStatus.New] one can be chosen. */
@Composable
fun BvVideoRow(
    video: Video,
    status: VideoStatus,
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    MediaRow(
        videoId = video.id,
        title = video.title,
        detail = listOfNotNull(video.durationSecs?.let(::formatDuration), video.channel).joinToString(" · "),
        selected = selected,
        modifier = modifier
            .background(background)
            .toggleable(
                value = selected,
                enabled = status == VideoStatus.New,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            ),
    ) {
        when (status) {
            VideoStatus.New -> Unit
            VideoStatus.Downloading -> BvStatusChip(DownloadStage.Downloading)
            VideoStatus.Owned -> BvOwnedChip()
        }
    }
}

/** [onOpen] goes to the track, once there is one. */
@Composable
fun BvDownloadRow(
    download: Download,
    onRetry: () -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
    onSearchSoulseek: (String) -> Unit = {},
    onConnectSoundCloud: () -> Unit = {},
) {
    val context = LocalContext.current
    MediaRow(
        videoId = download.videoId,
        title = download.title,
        detail = listOfNotNull(
            stringResource(download.source.label()),
            download.track?.sizeBytes?.let { Formatter.formatShortFileSize(context, it) },
            formatDay(download.date),
            download.playlists.joinToString { it.name }.ifEmpty { null },
        ).joinToString(" · "),
        modifier = if (onOpen == null) modifier else modifier.clickable(onClickLabel = stringResource(R.string.download_open), onClick = onOpen),
    ) {
        BvStatusChip(download.stage)
        if (download.stage == DownloadStage.Failed) {
            val problem = DownloadProblem.of(download.error)
            Text(
                stringResource(problem.explanation()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow {
                if (problem == DownloadProblem.SignInRequired || problem == DownloadProblem.Private) {
                    TextButton(onClick = onConnect) { Text(stringResource(R.string.youtube_open)) }
                }
                if (problem == DownloadProblem.SoundCloudSignIn) {
                    TextButton(onClick = onConnectSoundCloud) { Text(stringResource(R.string.soundcloud_sign_in)) }
                }
                if (problem == DownloadProblem.NotOnYouTube) {
                    // Searching again on YouTube would hear the same candidates.
                    TextButton(onClick = { onSearchSoulseek(download.title.orEmpty()) }) {
                        Text(stringResource(R.string.download_search_soulseek))
                    }
                } else if (problem != DownloadProblem.Protected && problem != DownloadProblem.PreviewOnly) {
                    // Those would fail the same way again.
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }
        }
    }
}

fun DownloadSource.label(): Int = when (this) {
    DownloadSource.YouTube -> R.string.source_youtube
    DownloadSource.Soulseek -> R.string.source_soulseek
    DownloadSource.SoundCloud -> R.string.source_soundcloud
}

private fun DownloadProblem.explanation(): Int = when (this) {
    DownloadProblem.SignInRequired -> R.string.problem_sign_in
    DownloadProblem.SoundCloudSignIn -> R.string.problem_soundcloud_sign_in
    DownloadProblem.Protected -> R.string.problem_drm
    DownloadProblem.PreviewOnly -> R.string.problem_preview
    DownloadProblem.Private -> R.string.problem_private
    DownloadProblem.Unavailable -> R.string.problem_unavailable
    DownloadProblem.SoulseekOffline -> R.string.problem_soulseek_offline
    DownloadProblem.NoSource -> R.string.problem_no_source
    DownloadProblem.NotWhatItClaimed -> R.string.problem_not_what_it_claimed
    DownloadProblem.NotOnYouTube -> R.string.problem_not_on_youtube
    DownloadProblem.Cancelled -> R.string.problem_cancelled
    DownloadProblem.Other -> R.string.problem_other
}

@Composable
private fun MediaRow(
    videoId: String?,
    title: String?,
    detail: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    below: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        Thumbnail(videoId, selected)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
            Text(
                title ?: stringResource(R.string.video_untitled),
                style = MaterialTheme.typography.bodyLarge,
                // Three lines: choosing the right version depends on reading it whole.
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(detail, style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            below()
        }
    }
}

/**
 * Comes straight from YouTube's image server, through Coil's own HTTP client:
 * the app's would send it the session token.
 */
@Composable
private fun Thumbnail(videoId: String?, selected: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(BvTheme.spacing.thumbnail).aspectRatio(16f / 9f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Underneath, so it shows while the image loads and if it can't.
            Icon(
                painterResource(R.drawable.ic_library_music),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (videoId != null && !isSpotify(videoId)) {
                AsyncImage(
                    model = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Preview
@Preview(fontScale = 2f)
@Composable
private fun VideoRowsPreview() {
    val video = Video("a", "Solar Drift (Extended Mix) [Official Audio]", "Some Label", 372.0)
    BvTheme {
        Surface {
            Column {
                BvVideoRow(video, VideoStatus.New, selected = false, onToggle = {})
                BvVideoRow(video, VideoStatus.New, selected = true, onToggle = {})
                BvVideoRow(video, VideoStatus.Owned, selected = false, onToggle = {})
                BvDownloadRow(
                    Download(1, DownloadSource.YouTube, "a", "Solar Drift", DownloadStage.Failed, Instant.EPOCH, "Private video", null, listOf(Download.Target("p", "Warm up"))),
                    onRetry = {},
                    onConnect = {},
                )
            }
        }
    }
}
