package com.beatvault.app.ui.ongoing

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.beatvault.app.R
import com.beatvault.app.export.fraction
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Transfers
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.files.FileCopyStatus
import com.beatvault.app.files.doneText

object OngoingTags {
    const val TRANSFERS = "ongoing.transfers"
    const val EXPORT = "ongoing.export"
    const val FILES = "ongoing.files"
}

/** What goes on in the app, for the bottom right corner of whatever screen is open. */
class Corner(
    val state: Ongoing = Ongoing(),
    val onOpenExport: () -> Unit = {},
    val onOpenDownloads: () -> Unit = {},
    val onSeeRecent: () -> Unit = {},
    val onFilesSeen: () -> Unit = {},
)

val LocalCorner = compositionLocalOf { Corner() }

/** What the open screen already shows, which its corner leaves out. */
enum class Showing { Nothing, Downloads, Export }

/** For the floating button of every screen: what is going on and, below it, the screen's own [button]. */
@Composable
fun BvFloating(showing: Showing = Showing.Nothing, button: @Composable () -> Unit = {}) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        val corner = LocalCorner.current
        if (corner.state.hasExport(showing)) ExportPill(corner.state.export, corner.onOpenExport)
        if (corner.state.files != FileCopyStatus.Idle) FilesPill(corner.state.files, corner.onFilesSeen)
        corner.state.transfersToTell(showing)?.let { TransfersPill(it, corner.onOpenDownloads, corner.onSeeRecent) }
        button()
    }
}

/** Lets the last row of a list scroll clear of what [BvFloating] shows. */
@Composable
fun belowFloating(showing: Showing = Showing.Nothing, button: Boolean = false): PaddingValues {
    val state = LocalCorner.current.state
    val pills = listOf(state.hasExport(showing), state.files != FileCopyStatus.Idle, state.transfersToTell(showing) != null).count { it }
    val spacing = BvTheme.spacing
    return PaddingValues(
        bottom = spacing.l + (spacing.touchTarget + spacing.m) * pills + if (button) spacing.touchTargetLarge + spacing.l else 0.dp,
    )
}

private fun Ongoing.hasExport(showing: Showing) = export != ExportStatus.Idle && showing != Showing.Export

/** On the Downloads tab only that all went well is news. */
private fun Ongoing.transfersToTell(showing: Showing) =
    transfers?.takeIf { showing != Showing.Downloads || (!it.isActive && it.failed == 0) }

/** Keeps [viewModel] up to date while the app is in sight, and asks once to show notifications. */
@Composable
fun FollowOngoingWork(viewModel: OngoingViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    // Whatever the answer: without permission it goes on just the same, only without saying so.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val moving = state.transfers?.isActive == true
    LaunchedEffect(moving) {
        if (moving && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity?.canAskForNotifications() == true) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

private fun Activity.canAskForNotifications(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
    // Android wants it explained because the user has already said no.
    !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

@Composable
private fun TransfersPill(transfers: Transfers, onOpenDownloads: () -> Unit, onSeeRecent: () -> Unit) {
    when {
        transfers.isActive -> Pill(
            icon = R.drawable.ic_download,
            text = stringResource(R.string.ongoing_count, transfers.ended, transfers.total),
            description = stringResource(R.string.transfers_progress, transfers.ended, transfers.total),
            // A ring with nothing filled in would look still.
            progress = if (transfers.ended == 0) Progress.Unknown else Progress.Of(transfers.ended.toFloat() / transfers.total),
            onClick = onOpenDownloads,
            tag = OngoingTags.TRANSFERS,
        )
        transfers.failed > 0 -> {
            val text = pluralStringResource(R.plurals.transfers_failed, transfers.failed, transfers.failed)
            Pill(R.drawable.ic_error, text, text, Progress.Ended, onOpenDownloads, OngoingTags.TRANSFERS, wrong = true)
        }
        transfers.ready > 0 -> {
            val text = pluralStringResource(R.plurals.ongoing_ready, transfers.ready, transfers.ready)
            Pill(R.drawable.ic_check, text, text, Progress.Ended, onSeeRecent, OngoingTags.TRANSFERS)
        }
    }
}

@Composable
private fun ExportPill(status: ExportStatus, onOpen: () -> Unit) {
    when (status) {
        ExportStatus.Idle -> Unit
        is ExportStatus.Copying -> {
            val fraction = status.fraction
            val percent = fraction?.let { stringResource(R.string.ongoing_percent, (it * 100).toInt()) }
            val copying = stringResource(R.string.export_copying)
            Pill(
                icon = R.drawable.ic_usb,
                text = percent ?: copying,
                description = listOfNotNull(copying, percent).joinToString(": "),
                progress = fraction?.let(Progress::Of) ?: Progress.Unknown,
                onClick = onOpen,
                tag = OngoingTags.EXPORT,
            )
        }
        is ExportStatus.Waiting -> {
            val text = stringResource(if (status.problem == ExportProblem.UsbGone) R.string.export_waiting_usb else R.string.export_waiting_network)
            Pill(R.drawable.ic_usb, text, text, Progress.Ended, onOpen, OngoingTags.EXPORT, wrong = true)
        }
        is ExportStatus.Stopped -> {
            val text = stringResource(R.string.export_stopped)
            Pill(R.drawable.ic_error, text, text, Progress.Ended, onOpen, OngoingTags.EXPORT, wrong = true)
        }
        is ExportStatus.Done -> {
            val text = stringResource(R.string.export_done)
            Pill(R.drawable.ic_check, text, text, Progress.Ended, onOpen, OngoingTags.EXPORT)
        }
    }
}

@Composable
private fun FilesPill(status: FileCopyStatus, onSeen: () -> Unit) {
    when (status) {
        FileCopyStatus.Idle -> Unit
        is FileCopyStatus.Copying -> Pill(
            icon = R.drawable.ic_download,
            text = stringResource(R.string.ongoing_count, status.done, status.total),
            description = listOf(stringResource(R.string.files_saving), stringResource(R.string.ongoing_count, status.done, status.total)).joinToString(": "),
            progress = if (status.done == 0) Progress.Unknown else Progress.Of(status.done.toFloat() / status.total),
            onClick = {},
            tag = OngoingTags.FILES,
        )
        is FileCopyStatus.Waiting -> {
            val text = stringResource(R.string.files_waiting)
            Pill(R.drawable.ic_download, text, text, Progress.Ended, {}, OngoingTags.FILES, wrong = true)
        }
        is FileCopyStatus.Done -> {
            val wrong = status.folderGone || status.failed.isNotEmpty()
            val text = doneText(LocalContext.current, status)
            Pill(if (wrong) R.drawable.ic_error else R.drawable.ic_check, text, text, Progress.Ended, onSeen, OngoingTags.FILES, wrong = wrong)
        }
    }
}

private sealed interface Progress {
    data class Of(val fraction: Float) : Progress
    data object Unknown : Progress

    /** Nothing moves: how it ended, or what it waits for. */
    data object Ended : Progress
}

@Composable
private fun Pill(
    @DrawableRes icon: Int,
    text: String,
    description: String,
    progress: Progress,
    onClick: () -> Unit,
    tag: String,
    wrong: Boolean = false,
) {
    val accent = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = BvTheme.spacing.xs,
        modifier = Modifier.testTag(tag).clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            // Every step would talk over the music; that it has ended is worth hearing.
            if (progress == Progress.Ended) liveRegion = LiveRegionMode.Polite
            onClick { onClick(); true }
        },
    ) {
        Row(
            Modifier.heightIn(min = BvTheme.spacing.touchTarget).padding(start = BvTheme.spacing.s, end = BvTheme.spacing.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
        ) {
            Box(Modifier.size(BvTheme.spacing.xxl), contentAlignment = Alignment.Center) {
                val ring = Modifier.size(BvTheme.spacing.xxl)
                when (progress) {
                    is Progress.Of -> CircularProgressIndicator(progress = { progress.fraction }, modifier = ring, strokeWidth = BvTheme.spacing.ring)
                    Progress.Unknown -> CircularProgressIndicator(ring, strokeWidth = BvTheme.spacing.ring)
                    Progress.Ended -> Unit
                }
                Icon(painterResource(icon), contentDescription = null, tint = accent, modifier = Modifier.size(BvTheme.spacing.iconSmall))
            }
            Text(text, style = BvTheme.type.numericSmall)
        }
    }
}

@Preview
@Preview(fontScale = 2f)
@Composable
private fun OngoingPreview() {
    BvTheme {
        Column(horizontalAlignment = Alignment.End) {
            for (state in listOf(
                Ongoing(Transfers(9, 3), ExportStatus.Copying(450, 1_000)),
                Ongoing(Transfers(0, 12), ExportStatus.Waiting(ExportProblem.UsbGone)),
                Ongoing(Transfers(0, 10, 2)),
            )) CompositionLocalProvider(LocalCorner provides Corner(state)) { BvFloating() }
        }
    }
}
