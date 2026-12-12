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
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.youtube.DownloadStage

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
}

/** For a video that needs no downloading. */
@Composable
fun BvOwnedChip(modifier: Modifier = Modifier) =
    Chip(R.string.add_owned, R.drawable.ic_check, BvTheme.colors.statusAnalyzed, modifier)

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
