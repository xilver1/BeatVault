package com.beatvault.app.ui.playlists

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistNameDialog
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist

@Composable
fun PlaylistsRoute(
    onOpen: (String) -> Unit,
    onExport: () -> Unit,
    bottomBar: @Composable () -> Unit,
    accountMenu: @Composable () -> Unit,
    viewModel: PlaylistsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    PlaylistsScreen(
        state = state,
        onOpen = onOpen,
        onCreate = viewModel::onCreate,
        onRefresh = viewModel::onRefresh,
        onExport = onExport,
        snackbar = snackbar,
        bottomBar = bottomBar,
        accountMenu = accountMenu,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    state: PlaylistsUiState,
    onOpen: (String) -> Unit,
    onCreate: (String) -> Unit,
    onRefresh: () -> Unit,
    onExport: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    accountMenu: @Composable () -> Unit = {},
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.playlists_title)) },
                actions = {
                    BvIconButton(R.drawable.ic_usb, stringResource(R.string.export_title), onExport)
                    accountMenu()
                },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            BvFloating {
                BvActionButton(R.drawable.ic_add, stringResource(R.string.playlist_new), onClick = { creating = true })
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.sync.running && state.sync.requestedByUser,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val playlists = state.playlists
            val error = state.sync.error
            when {
                playlists == null -> BvLoading()
                playlists.isNotEmpty() -> Column {
                    if (error != null) BvStaleBanner(error)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating(button = true)) {
                        items(playlists, key = { it.id }) { BvPlaylistCard(it, onClick = { onOpen(it.id) }) }
                    }
                }
                state.sync.running -> BvLoading()
                error != null -> BvErrorState(error, onRefresh)
                else -> BvEmptyState(
                    R.drawable.ic_queue_music,
                    stringResource(R.string.playlists_empty),
                    stringResource(R.string.playlists_empty_body),
                )
            }
        }
    }
    if (creating) {
        BvPlaylistNameDialog(
            title = stringResource(R.string.playlist_new),
            confirmLabel = stringResource(R.string.action_create),
            taken = state.playlists.orEmpty().map { it.name },
            onConfirm = {
                creating = false
                onCreate(it)
            },
            onDismiss = { creating = false },
        )
    }
}

@Preview
@Composable
private fun PlaylistsPreview() {
    val playlists = listOf(Playlist("1", "Techno Peak", 42), Playlist("2", "Warm up", 1), Playlist("3", "Vacía", 0))
    BvTheme { PlaylistsScreen(PlaylistsUiState(playlists), {}, {}, {}) }
}
