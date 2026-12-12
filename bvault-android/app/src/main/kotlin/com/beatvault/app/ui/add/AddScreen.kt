package com.beatvault.app.ui.add

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvDownloadRow
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvVideoRow
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.youtube.Download
import com.beatvault.core.youtube.DownloadStage
import com.beatvault.core.youtube.Video

object AddTags {
    const val SEARCH = "add.search"
    const val DOWNLOAD = "add.download"
}

/** What the add screen can ask for. */
class AddActions(
    val onQueryChange: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onLeaveSearch: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onToggleAll: () -> Unit = {},
    val onDownload: (Playlist?) -> Unit = {},
    val onDownloadToNew: (String) -> Unit = {},
    val onRetry: (Download) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onOpenYouTube: () -> Unit = {},
)

@Composable
fun AddRoute(
    sharedText: String?,
    onSharedTextTaken: () -> Unit,
    onOpenYouTube: () -> Unit,
    bottomBar: @Composable () -> Unit,
    accountMenu: @Composable () -> Unit,
    viewModel: AddViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.followDownloads() }
    }
    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            viewModel.onShared(sharedText)
            onSharedTextTaken()
        }
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    AddScreen(
        state = state,
        query = query,
        actions = remember(viewModel, onOpenYouTube) {
            AddActions(
                onQueryChange = viewModel::onQueryChange,
                onSearch = viewModel::onSearch,
                onLeaveSearch = viewModel::onLeaveSearch,
                onToggle = viewModel::onToggle,
                onToggleAll = viewModel::onToggleAll,
                onDownload = viewModel::onDownload,
                onDownloadToNew = viewModel::onDownloadToNew,
                onRetry = viewModel::onRetry,
                onRefresh = viewModel::onRefresh,
                onOpenYouTube = onOpenYouTube,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
        accountMenu = accountMenu,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddScreen(
    state: AddUiState,
    query: String,
    actions: AddActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    accountMenu: @Composable () -> Unit = {},
) {
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = state.search != SearchState.None, onBack = actions.onLeaveSearch)
    Scaffold(
        // Shrinks with the keyboard, which would otherwise cover the download
        // button. The tabs give up their place meanwhile.
        modifier = Modifier.imePadding(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.add_title)) }, actions = { accountMenu() }) },
        bottomBar = { if (!WindowInsets.isImeVisible) bottomBar() },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (state.selection.isNotEmpty()) {
                BvActionButton(
                    icon = R.drawable.ic_download,
                    label = pluralStringResource(R.plurals.add_download, state.selection.size, state.selection.size),
                    onClick = { choosingPlaylist = true },
                    busy = state.submitting,
                    modifier = Modifier.testTag(AddTags.DOWNLOAD),
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            BvSearchField(
                query = query,
                onQueryChange = actions.onQueryChange,
                placeholder = stringResource(R.string.add_search),
                onSearch = actions.onSearch,
                modifier = Modifier.testTag(AddTags.SEARCH),
            )
            when (val search = state.search) {
                SearchState.None -> Downloads(state, actions)
                SearchState.Running -> BvLoading()
                is SearchState.Failed -> when (search.error) {
                    AppError.YouTubeSignIn, AppError.NotFound -> BvEmptyState(
                        R.drawable.ic_queue_music,
                        stringResource(R.string.add_playlist_hidden),
                        stringResource(R.string.add_playlist_hidden_body),
                        actionLabel = stringResource(R.string.youtube_open),
                        onAction = actions.onOpenYouTube,
                    )
                    else -> BvErrorState(search.error, onRetry = actions.onSearch)
                }
                is SearchState.Found -> Results(search, state, actions)
            }
        }
    }
    if (choosingPlaylist) {
        val close = { choosingPlaylist = false }
        BvPlaylistSheet(
            title = stringResource(R.string.add_choose_playlist),
            playlists = state.playlists,
            suggestedName = (state.search as? SearchState.Found)?.playlist.orEmpty(),
            onNone = {
                close()
                actions.onDownload(null)
            },
            onChoose = {
                close()
                actions.onDownload(it)
            },
            onCreate = {
                close()
                actions.onDownloadToNew(it)
            },
            onDismiss = close,
        )
    }
}

@Composable
private fun Results(found: SearchState.Found, state: AddUiState, actions: AddActions) {
    val videos = found.videos
    if (videos.isEmpty()) {
        BvEmptyState(
            R.drawable.ic_search,
            stringResource(R.string.library_no_results),
            stringResource(R.string.add_no_results_body),
        )
        return
    }
    val focus = LocalFocusManager.current
    LazyColumn(Modifier.fillMaxSize().padding(top = BvTheme.spacing.s), contentPadding = BvTheme.spacing.belowFab) {
        if (found.playlist != null) item { PlaylistHeader(found.playlist, videos, state, actions.onToggleAll) }
        items(videos, key = { it.id }) { video ->
            BvVideoRow(
                video,
                status = state.statusOf(video.id),
                selected = video.id in state.selection,
                onToggle = {
                    focus.clearFocus() // done typing: make room for the results
                    actions.onToggle(video.id)
                },
            )
        }
    }
}

@Composable
private fun PlaylistHeader(title: String, videos: List<Video>, state: AddUiState, onToggleAll: () -> Unit) {
    val available = videos.count { state.statusOf(it.id) == VideoStatus.New }
    Column(Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(
                    pluralStringResource(R.plurals.video_count, videos.size, videos.size),
                    (videos.size - available).takeIf { it > 0 }?.let { pluralStringResource(R.plurals.video_owned_count, it, it) },
                ).joinToString(" · "),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (available > 0) {
                TextButton(onClick = onToggleAll) {
                    Text(stringResource(if (state.selection.size == available) R.string.add_choose_none else R.string.add_choose_all))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Downloads(state: AddUiState, actions: AddActions) {
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = actions.onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        val downloads = state.downloads
        val error = state.downloadsError
        when {
            downloads == null && error != null -> BvErrorState(error, actions.onRefresh)
            downloads == null -> BvLoading()
            downloads.isEmpty() -> BvEmptyState(
                R.drawable.ic_download,
                stringResource(R.string.add_empty),
                stringResource(R.string.add_empty_body),
                actionLabel = stringResource(R.string.youtube_mine),
                onAction = actions.onOpenYouTube,
            )
            else -> Column {
                if (error != null) BvStaleBanner(error)
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        BvPlaylistCard(
                            name = stringResource(R.string.youtube_mine),
                            detail = null,
                            icon = R.drawable.ic_queue_music,
                            onClick = actions.onOpenYouTube,
                        )
                    }
                    item {
                        Text(
                            stringResource(R.string.add_downloads),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m)
                                .semantics { heading() },
                        )
                    }
                    items(downloads, key = { it.jobId }) { BvDownloadRow(it, onRetry = { actions.onRetry(it) }, onConnect = actions.onOpenYouTube) }
                }
            }
        }
    }
}

@Preview
@Composable
private fun DownloadsPreview() {
    val downloads = DownloadStage.entries.mapIndexed { i, stage -> Download(i.toLong(), "", null, "Solar Drift", stage) }
    BvTheme { AddScreen(AddUiState(downloads = downloads), "", AddActions()) }
}

@Preview
@Composable
private fun ResultsPreview() {
    val videos = listOf(Video("a", "Solar Drift (Extended Mix)", "Label", 372.0), Video("b", "Solar Drift", "Fan", 201.0))
    BvTheme { AddScreen(AddUiState(SearchState.Found(videos), setOf("a")), "solar drift", AddActions()) }
}
