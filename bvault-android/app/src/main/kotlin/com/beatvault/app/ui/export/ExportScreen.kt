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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.export.timeLeft
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.Showing
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.export.ExportChoice
import com.beatvault.core.export.ExportPreview
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.ServerCopy
import com.beatvault.core.export.UsbContents
import com.beatvault.core.export.UsbPlaylistInfo
import com.beatvault.core.library.Playlist
import com.beatvault.engine.export.UsbMerger.ChangeKind
import com.beatvault.engine.export.UsbMerger.PlaylistChange

/** What the user can do on the export screen. */
class ExportActions(
    val onBack: () -> Unit = {},
    val onPickUsb: () -> Unit = {},
    val onReadUsb: () -> Unit = {},
    val onAdd: (id: String) -> Unit = {},
    val onUpdate: (name: String) -> Unit = {},
    val onRemove: (name: String) -> Unit = {},
    val onUpdateAll: () -> Unit = {},
    /** Of a playlist on the stick, by its name there. */
    val onEdit: (name: String) -> Unit = {},
    /** Of a new one: null for another, or the name of one made already. */
    val onEditNew: (name: String?) -> Unit = {},
    val onEditing: (Editing) -> Unit = {},
    val onEditDone: () -> Unit = {},
    val onEditCancel: () -> Unit = {},
    val onDropNew: (name: String) -> Unit = {},
    val onPrepare: () -> Unit = {},
    val onBackToChoosing: () -> Unit = {},
    val onConfirm: (replaceChangedOnPlayer: Boolean, removeOrphans: Boolean) -> Unit = { _, _ -> },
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
            onAdd = viewModel::onAdd,
            onUpdate = viewModel::onUpdate,
            onRemove = viewModel::onRemove,
            onUpdateAll = viewModel::onUpdateAll,
            onEdit = viewModel::onEdit,
            onEditNew = viewModel::onEditNew,
            onEditing = viewModel::onEditing,
            onEditDone = viewModel::onEditDone,
            onEditCancel = viewModel::onEditCancel,
            onDropNew = viewModel::onDropNew,
            onPrepare = viewModel::onPrepare,
            onBackToChoosing = viewModel::onBackToChoosing,
            onConfirm = { replaceChanged, removeOrphans ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                viewModel.onConfirm(replaceChanged, removeOrphans)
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
            BvFloating(Showing.Export) {
                if (choosing != null && choosing.choice.size > 0 && !choosing.leavesNothing) {
                    BvActionButton(
                        icon = R.drawable.ic_usb,
                        label = choosing.preparing?.let { preparingText(it) }
                            ?: pluralStringResource(R.plurals.export_prepare, choosing.choice.size, choosing.choice.size),
                        onClick = actions.onPrepare,
                        busy = choosing.preparing != null,
                    )
                }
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
    val context = LocalContext.current
    val enabled = state.preparing == null
    state.editing?.let { editing ->
        UsbPlaylistEditor(editing, state.catalog, state.takenNames, actions.onEditing, actions.onEditDone, actions.onEditCancel)
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = belowFloating(Showing.Export, button = true)) {
        item {
            SectionTitle(
                stringResource(R.string.export_on_usb),
                stringResource(R.string.export_free, Formatter.formatShortFileSize(context, state.usb.freeBytes)),
            )
        }
        if (state.usb.playlists.isEmpty()) item { Note(stringResource(R.string.export_usb_empty)) }
        items(state.usb.playlists, key = { "usb:" + it.name }) { playlist ->
            UsbPlaylistRow(
                playlist, enabled,
                updating = playlist.name in state.choice.update,
                removing = playlist.name in state.choice.remove,
                edited = state.choice.edits[playlist.name],
                onUpdate = { actions.onUpdate(playlist.name) },
                onRemove = { actions.onRemove(playlist.name) },
                onEdit = { actions.onEdit(playlist.name) },
            )
        }
        items(state.choice.created.entries.toList(), key = { "new:" + it.key }) { (name, members) ->
            NewPlaylistRow(name, members.size, enabled, onEdit = { actions.onEditNew(name) }, onDrop = { actions.onDropNew(name) })
        }
        item {
            Row(Modifier.padding(horizontal = BvTheme.spacing.s)) {
                TextButton(onClick = { actions.onEditNew(null) }, enabled = enabled) { Text(stringResource(R.string.export_new_playlist)) }
            }
            Row(Modifier.padding(horizontal = BvTheme.spacing.s)) {
                if (state.usb.playlists.count { it.onServer is ServerCopy.Changed } > 1) {
                    TextButton(onClick = actions.onUpdateAll, enabled = enabled) { Text(stringResource(R.string.export_update_all)) }
                }
                TextButton(onClick = actions.onPickUsb, enabled = enabled) { Text(stringResource(R.string.export_pick_other_usb)) }
            }
            if (state.leavesNothing) {
                Text(
                    stringResource(R.string.export_leaves_nothing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        item { SectionTitle(stringResource(R.string.export_add_title)) }
        if (state.others.isEmpty()) item { Note(stringResource(R.string.export_all_there)) }
        items(state.others, key = { it.id }) { playlist ->
            CheckRow(
                title = playlist.name,
                detail = pluralStringResource(R.plurals.track_count, playlist.trackCount, playlist.trackCount),
                checked = playlist.id in state.choice.add,
                enabled = enabled && playlist.trackCount > 0,
                onToggle = { actions.onAdd(playlist.id) },
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (detail != null) {
            Text(detail, style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
)

/** With no chip chosen, the playlist stays as it is. [edited]: its members once edited by hand. */
@Composable
private fun UsbPlaylistRow(
    playlist: UsbPlaylistInfo,
    enabled: Boolean,
    updating: Boolean,
    removing: Boolean,
    edited: List<String>?,
    onUpdate: () -> Unit,
    onRemove: () -> Unit,
    onEdit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)) {
        Text(playlist.name, style = MaterialTheme.typography.bodyLarge)
        val count = edited?.size ?: playlist.trackCount
        Text(
            pluralStringResource(R.plurals.track_count, count, count) + " · " +
                if (edited != null) stringResource(R.string.export_edited) else playlist.onServer.text(),
            style = BvTheme.type.numericSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            Choice(R.string.export_edit, R.string.export_edit_this, playlist.name, edited != null && !removing, enabled, onEdit)
            if (playlist.onServer is ServerCopy.Changed) {
                Choice(R.string.export_update, R.string.export_update_this, playlist.name, updating, enabled, onUpdate)
            }
            Choice(R.string.export_remove, R.string.export_remove_this, playlist.name, removing, enabled, onRemove)
        }
    }
}

/** One made here, not yet on the stick. */
@Composable
private fun NewPlaylistRow(name: String, count: Int, enabled: Boolean, onEdit: () -> Unit, onDrop: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        Text(
            pluralStringResource(R.plurals.track_count, count, count) + " · " + stringResource(R.string.export_new),
            style = BvTheme.type.numericSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            Choice(R.string.export_edit, R.string.export_edit_this, name, true, enabled, onEdit)
            Choice(R.string.export_drop_new, R.string.export_drop_new_this, name, false, enabled, onDrop)
        }
    }
}

@Composable
private fun Choice(label: Int, description: Int, name: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val spoken = stringResource(description, name)
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(stringResource(label)) },
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
        modifier = Modifier.semantics { contentDescription = spoken },
    )
}

@Composable
private fun ServerCopy.text(): String = when (this) {
    ServerCopy.Same -> stringResource(R.string.export_same)
    ServerCopy.Gone -> stringResource(R.string.export_gone)
    ServerCopy.None -> stringResource(R.string.export_not_from_server)
    is ServerCopy.Changed -> listOfNotNull(
        deltaText(added, removed),
        newName?.let { stringResource(R.string.export_now_called, it) },
    ).joinToString(" · ")
}

/** Null if nothing came or went. */
@Composable
private fun deltaText(added: Int, removed: Int): String? = listOfNotNull(
    if (added > 0) pluralStringResource(R.plurals.export_added, added, added) else null,
    if (removed > 0) pluralStringResource(R.plurals.export_removed, removed, removed) else null,
).joinToString(" · ").ifEmpty { null }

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
    var removeOrphans by rememberSaveable { mutableStateOf(false) }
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
        val (kept, changed) = preview.changes.partition { it.kind == ChangeKind.Kept }
        changed.forEach { change ->
            Column(Modifier.padding(horizontal = BvTheme.spacing.l)) {
                Text(change.name, style = MaterialTheme.typography.bodyLarge)
                Text(change.text(), style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (kept.isNotEmpty()) Note(pluralStringResource(R.plurals.export_kept, kept.size, kept.size))
        if (preview.knownTracks > 0) Note(pluralStringResource(R.plurals.export_known_tracks, preview.knownTracks, preview.knownTracks))
        TrackNote(R.plurals.export_unplayable, preview.unplayable, preview.titles)
        TrackNote(R.plurals.export_not_analyzed, preview.notAnalyzed, preview.titles)
        if (preview.notInLibrary > 0) Note(pluralStringResource(R.plurals.export_not_in_library, preview.notInLibrary, preview.notInLibrary))
        if (preview.changedOnPlayer.isNotEmpty()) {
            CheckRow(
                title = stringResource(R.string.export_replace_changed),
                detail = withTitles(R.plurals.export_changed_on_player, preview.changedOnPlayer, preview.titles),
                checked = replaceChanged,
                enabled = true,
                onToggle = { replaceChanged = !replaceChanged },
            )
        }
        if (preview.orphanTracks > 0) {
            CheckRow(
                title = stringResource(R.string.export_remove_orphans, size(preview.orphanBytes)),
                detail = pluralStringResource(R.plurals.export_orphans, preview.orphanTracks, preview.orphanTracks),
                checked = removeOrphans,
                enabled = true,
                onToggle = { removeOrphans = !removeOrphans },
            )
        }
        if (preview.bytesMissing > 0) {
            Text(
                stringResource(R.string.export_no_space, size(preview.bytesMissing)) +
                    if (preview.orphanTracks > 0) " " + stringResource(R.string.export_no_space_orphans) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
            )
        }
        Button(
            onClick = { actions.onConfirm(replaceChanged, removeOrphans) },
            enabled = preview.bytesMissing == 0L,
            modifier = Modifier.padding(horizontal = BvTheme.spacing.l).fillMaxWidth(),
        ) { Text(stringResource(R.string.export_copy)) }
    }
}

@Composable
private fun PlaylistChange.text(): String {
    val before = renamedFrom
    return when (kind) {
        ChangeKind.Added -> listOfNotNull(
            pluralStringResource(R.plurals.export_playlist_added, added, added),
            before?.let { stringResource(R.string.export_name_taken, it) },
        )
        ChangeKind.Updated -> listOfNotNull(
            deltaText(added, removed) ?: stringResource(R.string.export_same_tracks),
            before?.let { stringResource(R.string.export_called_before, it) },
        )
        ChangeKind.Edited -> listOf(deltaText(added, removed) ?: stringResource(R.string.export_same_tracks_reordered))
        ChangeKind.Removed -> listOf(stringResource(R.string.export_playlist_removed))
        ChangeKind.Kept -> emptyList()
    }.joinToString(" · ")
}

@Composable
private fun TrackNote(text: Int, hashes: List<String>, titles: Map<String, String>) {
    if (hashes.isNotEmpty()) Note(withTitles(text, hashes, titles))
}

/** Names as many tracks as there are titles for, and says how many more there are. */
@Composable
private fun withTitles(text: Int, hashes: List<String>, titles: Map<String, String>): String {
    val message = pluralStringResource(text, hashes.size, hashes.size)
    val named = hashes.mapNotNull(titles::get)
    if (named.isEmpty()) return message
    val more = hashes.size - named.size
    val list = named.joinToString(" · ") + if (more > 0) " " + stringResource(R.string.export_and_more, more) else ""
    return message + "\n" + list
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
            status.secondsLeft?.let { Text(timeLeft(context, it), style = BvTheme.type.numericSmall) }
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
    is ExportStatus.Done -> Panel(
        modifier, R.drawable.ic_check, stringResource(R.string.export_done),
        stringResource(
            R.string.export_done_contents,
            pluralStringResource(R.plurals.track_count, status.tracks, status.tracks),
            pluralStringResource(R.plurals.playlist_count, status.playlists, status.playlists),
        ),
        stringResource(R.string.export_done_body),
    ) {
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
    val usb = UsbContents(
        listOf(UsbPlaylistInfo("Warm up", 12, "2", ServerCopy.Changed(5, 1)), UsbPlaylistInfo("Cierre", 8, "4", ServerCopy.Same)),
        freeBytes = 12_000_000_000,
    )
    val others = listOf(Playlist("1", "Techno Peak", 42), Playlist("3", "Vacía", 0))
    BvTheme {
        ExportScreen(ExportUiState.Choosing(usb, others, ExportChoice(add = setOf("1"), update = setOf("Warm up"))), ExportActions())
    }
}

@Preview
@Composable
private fun RunningPreview() {
    BvTheme { ExportScreen(ExportUiState.Running(ExportStatus.Copying(300_000_000, 900_000_000)), ExportActions()) }
}
