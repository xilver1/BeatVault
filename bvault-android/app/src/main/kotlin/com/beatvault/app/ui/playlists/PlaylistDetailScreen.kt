package com.beatvault.app.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvDeletePlaylistDialog
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistNameDialog
import com.beatvault.app.ui.components.BvSelectionBar
import com.beatvault.app.ui.files.BvExportFilesButton
import com.beatvault.app.ui.files.ExportFilesActions
import com.beatvault.app.ui.files.ExportFilesState
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvTrackRow
import com.beatvault.app.ui.components.previewTracks
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist

/** What the playlist screen can ask for. */
class PlaylistDetailActions(
    val onBack: () -> Unit = {},
    val onOpenLibrary: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onPlay: (String) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onRemoveSelection: () -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onDelete: () -> Unit = {},
    val export: ExportFilesActions = ExportFilesActions(),
)

@Composable
fun PlaylistDetailRoute(
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: PlaylistDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val exportFiles by viewModel.exportFiles.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    val gone = state.loaded && state.playlist == null
    LaunchedEffect(gone) { if (gone) onBack() }
    PlaylistDetailScreen(
        state = state,
        actions = remember(viewModel, onBack, onOpenLibrary) {
            PlaylistDetailActions(
                onBack = onBack,
                onOpenLibrary = onOpenLibrary,
                onRefresh = viewModel::onRefresh,
                onPlay = viewModel::onPlay,
                onToggle = viewModel::onToggle,
                onClearSelection = viewModel::onClearSelection,
                onRemoveSelection = viewModel::onRemoveSelection,
                onRename = viewModel::onRename,
                onDelete = viewModel::onDelete,
                export = ExportFilesActions(
                    onShare = viewModel::onShareFiles,
                    onSave = viewModel::onSaveFiles,
                    onCancelShare = viewModel::onCancelShare,
                    onShared = viewModel::onShared,
                ),
            )
        },
        exportFiles = exportFiles,
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

private enum class OpenDialog { Rename, Delete }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    state: PlaylistDetailUiState,
    actions: PlaylistDetailActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    exportFiles: ExportFilesState = ExportFilesState(),
) {
    var dialog by rememberSaveable { mutableStateOf<OpenDialog?>(null) }
    val playlist = state.playlist
    Scaffold(
        topBar = {
            if (state.selection.isEmpty()) {
                TopAppBar(
                    title = { Text(playlist?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), actions.onBack)
                    },
                    actions = {
                        if (playlist != null) {
                            if (state.tracks.isNotEmpty()) {
                                BvExportFilesButton(
                                    state.tracks.size,
                                    exportFiles,
                                    actions.export,
                                    description = stringResource(R.string.files_export_playlist),
                                )
                            }
                            BvIconButton(R.drawable.ic_edit, stringResource(R.string.action_rename)) {
                                dialog = OpenDialog.Rename
                            }
                            BvIconButton(R.drawable.ic_delete, stringResource(R.string.playlist_delete)) {
                                dialog = OpenDialog.Delete
                            }
                        }
                    },
                )
            } else {
                BvSelectionBar(state.selection.size, actions.onClearSelection) {
                    BvIconButton(
                        R.drawable.ic_delete,
                        stringResource(R.string.action_remove_from_playlist),
                        actions.onRemoveSelection,
                    )
                    BvExportFilesButton(state.selection.size, exportFiles, actions.export)
                }
            }
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { BvFloating() },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.sync.running && state.sync.requestedByUser,
            onRefresh = actions.onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val error = state.sync.error
            when {
                playlist == null -> BvLoading()
                state.tracks.isNotEmpty() -> Column {
                    if (error != null) BvStaleBanner(error)
                    Summary(state)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating()) {
                        items(state.tracks, key = { it.hash }) { track ->
                            BvTrackRow(
                                track = track,
                                selected = track.hash in state.selection,
                                selecting = state.selection.isNotEmpty(),
                                playing = track.hash == state.playing,
                                onPlay = { actions.onPlay(track.hash) },
                                onToggle = { actions.onToggle(track.hash) },
                            )
                        }
                    }
                }
                state.sync.running -> BvLoading()
                // Never opened before, so there is no cached copy to fall back on.
                error != null -> BvErrorState(error, actions.onRefresh)
                else -> BvEmptyState(
                    R.drawable.ic_queue_music,
                    stringResource(R.string.playlist_empty),
                    stringResource(R.string.playlist_empty_body),
                    actionLabel = stringResource(R.string.playlist_open_library),
                    onAction = actions.onOpenLibrary,
                )
            }
        }
    }
    if (playlist == null) return
    when (dialog) {
        OpenDialog.Rename -> BvPlaylistNameDialog(
            title = stringResource(R.string.playlist_rename_title),
            confirmLabel = stringResource(R.string.action_rename),
            taken = state.otherNames,
            initial = playlist.name,
            renaming = true,
            onConfirm = {
                dialog = null
                actions.onRename(it)
            },
            onDismiss = { dialog = null },
        )
        OpenDialog.Delete -> BvDeletePlaylistDialog(
            name = playlist.name,
            onConfirm = {
                dialog = null
                actions.onDelete()
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

/** Is the set long enough, and is all of it ready? */
@Composable
private fun Summary(state: PlaylistDetailUiState) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
    ) {
        val count = state.tracks.size
        Text(pluralStringResource(R.plurals.track_count, count, count), style = BvTheme.type.numeric)
        if (state.totalSecs > 0) Text(formatDuration(state.totalSecs), style = BvTheme.type.numeric)
        val unanalyzed = state.unanalyzedCount
        if (unanalyzed > 0) {
            Text(
                pluralStringResource(R.plurals.unanalyzed_count, unanalyzed, unanalyzed),
                style = BvTheme.type.numeric,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Preview
@Composable
private fun PlaylistDetailPreview() {
    BvTheme {
        PlaylistDetailScreen(
            PlaylistDetailUiState(loaded = true, playlist = Playlist("1", "Techno Peak", 5), tracks = previewTracks),
            PlaylistDetailActions(),
        )
    }
}
