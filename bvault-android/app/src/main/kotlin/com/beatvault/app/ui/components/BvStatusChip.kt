package com.beatvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.soulseek.Confidence
import com.beatvault.core.soundcloud.SoundCloudQuality
import com.beatvault.core.upload.FileUpload

@Composable
fun BvStatusChip(status: AnalysisStatus, modifier: Modifier = Modifier) = when (status) {
    AnalysisStatus.Analyzed -> Chip(R.string.status_analyzed, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)
    AnalysisStatus.Pending -> Chip(R.string.status_pending, R.drawable.ic_schedule, BvTheme.colors.statusPending, modifier)
    AnalysisStatus.Running -> Chip(R.string.status_running, R.drawable.ic_sync, BvTheme.colors.statusRunning, modifier)
    AnalysisStatus.Failed -> Chip(R.string.status_failed, R.drawable.ic_error, BvTheme.colors.statusFailed, modifier)
}

@Composable
fun BvStatusChip(stage: DownloadStage, modifier: Modifier = Modifier) = when (stage) {
    DownloadStage.Queued -> Chip(R.string.stage_queued, R.drawable.ic_schedule, BvTheme.colors.statusPending, modifier)
    DownloadStage.Downloading -> Chip(R.string.stage_downloading, R.drawable.ic_download, BvTheme.colors.statusRunning, modifier)
    DownloadStage.Analyzing -> Chip(R.string.status_running, R.drawable.ic_sync, BvTheme.colors.statusRunning, modifier)
    DownloadStage.Ready -> Chip(R.string.stage_ready, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)
    DownloadStage.Failed -> Chip(R.string.status_failed, R.drawable.ic_error, BvTheme.colors.statusFailed, modifier)
    DownloadStage.AnalysisFailed ->
        Chip(R.string.stage_analysis_failed, R.drawable.ic_error, BvTheme.colors.statusFailed, modifier)
    DownloadStage.Waiting -> Chip(R.string.stage_waiting, R.drawable.ic_schedule, BvTheme.colors.statusPending, modifier)
}

/** For a video that needs no downloading. */
@Composable
fun BvOwnedChip(modifier: Modifier = Modifier) =
    Chip(R.string.add_owned, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)

@Composable
fun BvStatusChip(state: FileUpload.State, modifier: Modifier = Modifier) = when (state) {
    FileUpload.State.Waiting -> Chip(R.string.stage_queued, R.drawable.ic_schedule, BvTheme.colors.statusPending, modifier)
    FileUpload.State.Uploading -> Chip(R.string.upload_uploading, R.drawable.ic_sync, BvTheme.colors.statusRunning, modifier)
    FileUpload.State.Done -> Chip(R.string.upload_done, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)
    is FileUpload.State.Failed -> Chip(R.string.status_failed, R.drawable.ic_error, BvTheme.colors.statusFailed, modifier)
}

@Composable
fun BvConfidenceChip(confidence: Confidence, modifier: Modifier = Modifier) = when (confidence) {
    Confidence.High -> Chip(R.string.soulseek_sure, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)
    Confidence.Medium -> Chip(R.string.soulseek_likely, R.drawable.ic_search, BvTheme.colors.statusRunning, modifier)
    Confidence.Low -> Chip(R.string.soulseek_doubtful, R.drawable.ic_error, BvTheme.colors.statusPending, modifier)
}

/** For a track that isn't in the quality or format asked for. */
@Composable
fun BvNotAsAskedChip(modifier: Modifier = Modifier) =
    Chip(R.string.soulseek_not_as_asked, R.drawable.ic_error, BvTheme.colors.statusFailed, modifier)

/** For a track that nobody can send right now. */
@Composable
fun BvQueueChip(modifier: Modifier = Modifier) =
    Chip(R.string.soulseek_queue, R.drawable.ic_schedule, BvTheme.colors.statusPending, modifier)

/** What downloading a SoundCloud track would give, or why it can't be (milestone M25). */
@Composable
fun BvSoundCloudChip(quality: SoundCloudQuality, modifier: Modifier = Modifier) = when (quality) {
    SoundCloudQuality.Original -> Chip(R.string.soundcloud_original, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)
    SoundCloudQuality.Aac160 -> Chip(R.string.soundcloud_aac, R.drawable.ic_download, BvTheme.colors.statusRunning, modifier)
    SoundCloudQuality.Low -> Chip(R.string.soundcloud_low, R.drawable.ic_error, BvTheme.colors.statusPending, modifier)
    SoundCloudQuality.Drm -> Chip(R.string.soundcloud_drm, R.drawable.ic_cloud_off, BvTheme.colors.statusFailed, modifier)
    SoundCloudQuality.Preview -> Chip(R.string.soundcloud_preview, R.drawable.ic_cloud_off, BvTheme.colors.statusFailed, modifier)
    SoundCloudQuality.Blocked -> Chip(R.string.soundcloud_blocked, R.drawable.ic_cloud_off, BvTheme.colors.statusFailed, modifier)
}

/** A state as icon + text; colour only reinforces it (visual design §4.1). */
@Composable
private fun Chip(@StringRes label: Int, @DrawableRes icon: Int, color: Color, modifier: Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = color,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = BvTheme.spacing.s, vertical = BvTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(BvTheme.spacing.iconSmall))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}
