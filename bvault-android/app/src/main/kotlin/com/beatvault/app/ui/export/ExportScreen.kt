package com.beatvault.app.ui.export

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.export.ExportPreview
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.UsbPlaylistInfo
import com.beatvault.core.library.Playlist

/** What the user can do on the export screen. */
class ExportActions(
    val onBack: () -> Unit = {},
    val onPickUsb: () -> Unit = {},
    val onReadUsb: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onPrepare: () -> Unit = {},
    val onBackToChoosing: () -> Unit = {},
    val onConfirm: (replaceChangedOnPlayer: Boolean) -> Unit = {},
    val onResume: () -> Unit = {},
    val onFinish: () -> Unit = {},
)

@Composable
fun ExportRoute(onBack: () -> Unit, bottomBar: @Composable () -> Unit, viewModel: ExportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), viewModel::onUsbPicked)
    // Whatever the answer: without permission it copies just the same, only without saying so.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    ExportScreen(
        state = state,
        actions = ExportActions(
            onBack = onBack,
            onPickUsb = {
                try {
                    picker.launch(viewModel.pickerStart())
                } catch (_: ActivityNotFoundException) {
                    // A phone without a file picker can't reach a stick at all.
                }
            },
            onReadUsb = viewModel::onReadUsb,
            onToggle = viewModel::onToggle,
            onPrepare = viewModel::onPrepare,
            onBackToChoosing = viewModel::onBackToChoosing,
            onConfirm = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                viewModel.onConfirm(it)
            },
            onResume = viewModel::onResume,
            onFinish = viewModel::onFinish,
        ),
        bottomBar = bottomBar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(state: ExportUiState, actions: ExportActions, bottomBar: @Composable () -> Unit = {}) {
    val choosing = state as? ExportUiState.Choosing
    val canGoBackToChoosing = state is ExportUiState.Confirming || choosing?.preparing != null
    val goBack = if (canGoBackToChoosing) actions.onBackToChoosing else actions.onBack
    BackHandler(enabled = canGoBackToChoosing, onBack = actions.onBackToChoosing)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.export_title)) },
                navigationIcon = { BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), goBack) },
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = {
            if (choosing != null && choosing.selected.isNotEmpty()) {
                BvActionButton(
                    icon = R.drawable.ic_usb,
                    label = choosing.preparing?.let { preparingText(it) }
                        ?: pluralStringResource(R.plurals.export_prepare, choosing.selected.size, choosing.selected.size),
                    onClick = actions.onPrepare,
                    busy = choosing.preparing != null,
                )
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (state) {
            ExportUiState.Loading -> BvLoading(modifier)
            is ExportUiState.NoUsb -> BvEmptyState(
                icon = R.drawable.ic_usb,
                title = stringResource(if (state.wrongPlace) R.string.export_wrong_place else R.string.export_no_usb),
                body = stringResource(R.string.export_no_usb_body),
                modifier = modifier,
                actionLabel = stringResource(R.string.export_pick_usb),
                onAction = actions.onPickUsb,
            )
            is ExportUiState.Problem -> Problem(state.problem, actions, modifier)
            is ExportUiState.Choosing -> Choosing(state, actions, modifier)
            is ExportUiState.Confirming -> Confirming(state.preview, actions, modifier)
            is ExportUiState.Running -> Running(state.status, actions, modifier)
        }
    }
}

@Composable
private fun preparingText(preparing: Preparing): String =
    if (preparing.total == 0) stringResource(R.string.export_preparing)
    else stringResource(R.string.export_preparing_count, preparing.done, preparing.total)

@Composable
private fun Problem(problem: ExportProblem, actions: ExportActions, modifier: Modifier) {
    Panel(modifier, if (problem is ExportProblem.Server) R.drawable.ic_cloud_off else R.drawable.ic_error, problem.title(), problem.message()) {
        Button(onClick = actions.onReadUsb) { Text(stringResource(R.string.action_retry)) }
        TextButton(onClick = actions.onPickUsb) { Text(stringResource(R.string.export_pick_other_usb)) }
    }
}

@Composable
private fun Choosing(state: ExportUiState.Choosing, actions: ExportActions, modifier: Modifier) {
    val onUsb = state.onUsb.mapNotNull { it.sourceId }.toSet()
    LazyColumn(modifier.fillMaxSize(), contentPadding = BvTheme.spacing.belowFab) {
        item {
            Column(Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)) {
                Text(
                    if (state.onUsb.isEmpty()) stringResource(R.string.export_usb_empty)
                    else stringResource(R.string.export_usb_has, state.onUsb.joinToString { it.name }),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.export_choose),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = actions.onPickUsb) { Text(stringResource(R.string.export_pick_other_usb)) }
            }
        }
        items(state.playlists, key = { it.id }) { playlist ->
            CheckRow(
                title = playlist.name,
                detail = pluralStringResource(R.plurals.track_count, playlist.trackCount, playlist.trackCount) +
                    if (playlist.id in onUsb) " · " + stringResource(R.string.export_already_there) else "",
                checked = playlist.id in state.selected,
                enabled = state.preparing == null && playlist.trackCount > 0,
                onToggle = { actions.onToggle(playlist.id) },
            )
        }
    }
}

@Composable
private fun CheckRow(title: String, detail: String?, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Confirming(preview: ExportPreview, actions: ExportActions, modifier: Modifier) {
    var replaceChanged by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val size = { bytes: Long -> Formatter.formatShortFileSize(context, bytes) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = BvTheme.spacing.l),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        Text(
            if (preview.newTracks == 0) stringResource(R.string.export_nothing_new)
            else pluralStringResource(R.plurals.export_new_tracks, preview.newTracks, preview.newTracks, size(preview.bytesToWrite)),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
        )
        val known = preview.knownTracks.takeIf { it > 0 }
        val notAnalyzed = preview.notAnalyzed.takeIf { it > 0 }
        val notInLibrary = preview.notInLibrary.takeIf { it > 0 }
        listOfNotNull(
            known?.let { pluralStringResource(R.plurals.export_known_tracks, it, it) },
            notAnalyzed?.let { pluralStringResource(R.plurals.export_not_analyzed, it, it) },
            notInLibrary?.let { pluralStringResource(R.plurals.export_not_in_library, it, it) },
        ).forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
            )
        }
        if (preview.changedOnPlayer > 0) {
            CheckRow(
                title = stringResource(R.string.export_replace_changed),
                detail = pluralStringResource(R.plurals.export_changed_on_player, preview.changedOnPlayer, preview.changedOnPlayer),
                checked = replaceChanged,
                enabled = true,
                onToggle = { replaceChanged = !replaceChanged },
            )
        }
        if (preview.bytesMissing > 0) {
            Text(
                stringResource(R.string.export_no_space, size(preview.bytesMissing)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
            )
        }
        Button(
            onClick = { actions.onConfirm(replaceChanged) },
            enabled = preview.bytesMissing == 0L,
            modifier = Modifier.padding(horizontal = BvTheme.spacing.l).fillMaxWidth(),
        ) { Text(stringResource(R.string.export_copy)) }
    }
}

@Composable
private fun Running(status: ExportStatus, actions: ExportActions, modifier: Modifier) = when (status) {
    ExportStatus.Idle -> BvLoading(modifier)
    is ExportStatus.Copying -> {
        val context = LocalContext.current
        val known = status.bytesTotal > 0
        Panel(
            modifier, R.drawable.ic_usb, stringResource(R.string.export_copying),
            if (known) {
                stringResource(
                    R.string.export_progress,
                    Formatter.formatShortFileSize(context, status.bytesDone), Formatter.formatShortFileSize(context, status.bytesTotal),
                )
            } else {
                stringResource(R.string.export_checking)
            },
            stringResource(R.string.export_keep_plugged),
            announce = false,
        ) {
            if (known) {
                LinearProgressIndicator(progress = { status.bytesDone.toFloat() / status.bytesTotal }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            TextButton(onClick = actions.onFinish) { Text(stringResource(R.string.action_cancel)) }
        }
    }
    is ExportStatus.Waiting -> Panel(
        modifier, R.drawable.ic_schedule,
        stringResource(if (status.problem == ExportProblem.UsbGone) R.string.export_waiting_usb else R.string.export_waiting_network),
        stringResource(R.string.export_waiting_body),
    ) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = actions.onFinish) { Text(stringResource(R.string.action_cancel)) }
    }
    is ExportStatus.Stopped -> Panel(
        modifier, R.drawable.ic_error, stringResource(R.string.export_stopped),
        status.problem?.message() ?: stringResource(R.string.export_interrupted),
        stringResource(R.string.export_resumable),
    ) {
        Button(onClick = actions.onResume) { Text(stringResource(R.string.export_resume)) }
        TextButton(onClick = actions.onFinish) { Text(stringResource(R.string.export_discard)) }
    }
    ExportStatus.Done -> Panel(modifier, R.drawable.ic_check, stringResource(R.string.export_done), stringResource(R.string.export_done_body)) {
        Button(onClick = actions.onFinish) { Text(stringResource(R.string.export_close)) }
    }
}

/** One thing to say and what to do about it, in the middle of the screen. */
@Composable
private fun Panel(
    modifier: Modifier,
    icon: Int,
    title: String,
    vararg body: String,
    /** TalkBack reads it when it appears. Not for what changes every second. */
    announce: Boolean = true,
    actions: @Composable () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BvTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(BvTheme.spacing.iconLarge),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = if (announce) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
        )
        body.forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        actions()
    }
}

@Composable
private fun ExportProblem.title(): String = stringResource(
    when (this) {
        ExportProblem.UsbGone -> R.string.export_usb_gone
        ExportProblem.ForeignLibrary, ExportProblem.OtherAccount, ExportProblem.NewerApp -> R.string.export_usb_in_use
        else -> R.string.export_cannot
    },
)

@Composable
private fun ExportProblem.message(): String = when (this) {
    is ExportProblem.Server -> error.message()
    ExportProblem.UsbGone -> stringResource(R.string.export_usb_gone_body)
    ExportProblem.UsbFull -> stringResource(R.string.export_usb_full)
    ExportProblem.ForeignLibrary -> stringResource(R.string.export_foreign_library)
    ExportProblem.OtherAccount -> stringResource(R.string.export_other_account)
    ExportProblem.NewerApp -> stringResource(R.string.export_newer_app)
    ExportProblem.NothingToExport -> stringResource(R.string.export_nothing)
    ExportProblem.BuildFailed -> stringResource(R.string.export_build_failed)
    is ExportProblem.FilesFailed -> pluralStringResource(R.plurals.export_files_failed, count, count)
}

@Preview
@Composable
private fun ChoosingPreview() {
    val playlists = listOf(Playlist("1", "Techno Peak", 42), Playlist("2", "Warm up", 12), Playlist("3", "Vacía", 0))
    BvTheme {
        ExportScreen(ExportUiState.Choosing(listOf(UsbPlaylistInfo("Warm up", 12, "2")), playlists, setOf("1")), ExportActions())
    }
}

@Preview
@Composable
private fun RunningPreview() {
    BvTheme { ExportScreen(ExportUiState.Running(ExportStatus.Copying(300_000_000, 900_000_000)), ExportActions()) }
}
