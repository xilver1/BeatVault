package com.beatvault.app.ui.add

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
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
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvDownloadRow
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.components.BvSourceCard
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvStatusChip
import com.beatvault.app.ui.components.BvVideoRow
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.upload.FileUpload
import com.beatvault.core.youtube.Video

object AddTags {
    const val SEARCH = "add.search"
    const val DOWNLOAD = "add.download"
    const val YOUTUBE = "add.youtube"
    const val SOULSEEK = "add.soulseek"
    const val DRIVE = "add.drive"
    const val PHONE = "add.phone"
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
    /** The user's account and playlists. */
    val onOpenYouTubeAccount: () -> Unit = {},
    val onYouTube: () -> Unit = {},
    val onCloseYouTube: () -> Unit = {},
    val onSoulseek: () -> Unit = {},
    val onDrive: () -> Unit = {},
    val onPhone: () -> Unit = {},
    val onClearUploads: () -> Unit = {},
)

private const val AUDIO = "audio/*"

/** Drive's own file chooser. The system's also offers Drive, but hidden in a menu. */
private class PickFromDrive : ActivityResultContracts.GetMultipleContents() {
    override fun createIntent(context: Context, input: String) =
        super.createIntent(context, input).setPackage("com.google.android.apps.docs")
}

@Composable
fun AddRoute(
    sharedText: String?,
    onSharedTextTaken: () -> Unit,
    onOpenYouTubeAccount: () -> Unit,
    onOpenSoulseek: () -> Unit,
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
    // Chosen, but not yet where to.
    var files by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val phone = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { files = it.map(Uri::toString) }
    val drive = rememberLauncherForActivityResult(PickFromDrive()) { files = it.map(Uri::toString) }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    AddScreen(
        state = state,
        query = query,
        actions = remember(viewModel, onOpenYouTubeAccount, onOpenSoulseek) {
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
                onOpenYouTubeAccount = onOpenYouTubeAccount,
                onYouTube = viewModel::onOpenYouTube,
                onCloseYouTube = viewModel::onCloseYouTube,
                onSoulseek = onOpenSoulseek,
                onDrive = {
                    try {
                        drive.launch(AUDIO)
                    } catch (_: ActivityNotFoundException) {
                        phone.launch(AUDIO)
                    }
                },
                onPhone = { phone.launch(AUDIO) },
                onClearUploads = viewModel::onClearUploads,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
        accountMenu = accountMenu,
    )
    if (files.isNotEmpty()) {
        val upload = { playlist: String? ->
            viewModel.onFilesChosen(files, playlist)
            files = emptyList()
        }
        BvPlaylistSheet(
            title = stringResource(R.string.add_choose_playlist),
            playlists = state.playlists,
            onNone = { upload(null) },
            onChoose = { upload(it.name) },
            onCreate = { upload(it) },
            onDismiss = { files = emptyList() },
        )
    }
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
    val onBack = if (state.search == SearchState.None) actions.onCloseYouTube else actions.onLeaveSearch
    BackHandler(enabled = state.youTubeOpen, onBack = onBack)
    Scaffold(
        // Shrinks with the keyboard, which would otherwise cover the download
        // button. The tabs give up their place meanwhile.
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (state.youTubeOpen) R.string.source_youtube else R.string.add_title)) },
                navigationIcon = {
                    if (state.youTubeOpen) BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack)
                },
                actions = { accountMenu() },
            )
        },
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
        if (!state.youTubeOpen) {
            Sources(state, actions, Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.padding(padding)) {
            BvSearchField(
                query = query,
                onQueryChange = actions.onQueryChange,
                placeholder = stringResource(R.string.add_search),
                onSearch = actions.onSearch,
                modifier = Modifier.testTag(AddTags.SEARCH),
            )
            when (val search = state.search) {
                SearchState.None -> YouTubeStart(actions.onOpenYouTubeAccount)
                SearchState.Running -> BvLoading()
                is SearchState.Failed -> when (search.error) {
                    AppError.YouTubeSignIn, AppError.NotFound -> BvEmptyState(
                        R.drawable.ic_queue_music,
                        stringResource(R.string.add_playlist_hidden),
                        stringResource(R.string.add_playlist_hidden_body),
                        actionLabel = stringResource(R.string.youtube_open),
                        onAction = actions.onOpenYouTubeAccount,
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

/** Before searching: the playlists are the other way in. */
@Composable
private fun YouTubeStart(onOpenAccount: () -> Unit) {
    Column(Modifier.padding(top = BvTheme.spacing.m)) {
        BvPlaylistCard(
            name = stringResource(R.string.youtube_mine),
            detail = null,
            icon = R.drawable.ic_queue_music,
            onClick = onOpenAccount,
        )
        Detail(stringResource(R.string.add_youtube_hint))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sources(state: AddUiState, actions: AddActions, modifier: Modifier = Modifier) {
    val downloads = state.downloads
    val error = state.downloadsError
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = actions.onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BvTheme.spacing.l)) {
            item { Heading(stringResource(R.string.add_sources)) }
            item { SourceCards(actions) }
            if (state.uploads.isNotEmpty()) uploads(state.uploads, actions.onClearUploads)
            item { Heading(stringResource(R.string.add_downloads)) }
            if (error != null) item { BvStaleBanner(error) }
            if (downloads == null) {
                if (error == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l)) }
            } else {
                if (downloads.isEmpty()) item { Detail(stringResource(R.string.add_empty_body)) }
                items(downloads, key = { it.jobId }) {
                    BvDownloadRow(it, onRetry = { actions.onRetry(it) }, onConnect = actions.onOpenYouTubeAccount)
                }
            }
        }
    }
}

/** Two by two, both as tall as the one that needs more. */
@Composable
private fun SourceCards(actions: AddActions) {
    Column(Modifier.padding(horizontal = BvTheme.spacing.l), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
            val card = Modifier.weight(1f).fillMaxHeight()
            BvSourceCard(
                icon = R.drawable.ic_video,
                name = stringResource(R.string.source_youtube),
                detail = stringResource(R.string.source_youtube_body),
                onClick = actions.onYouTube,
                modifier = card.testTag(AddTags.YOUTUBE),
            )
            BvSourceCard(
                icon = R.drawable.ic_people,
                name = stringResource(R.string.source_soulseek),
                detail = stringResource(R.string.source_soulseek_body),
                onClick = actions.onSoulseek,
                modifier = card.testTag(AddTags.SOULSEEK),
            )
        }
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
            val card = Modifier.weight(1f).fillMaxHeight()
            BvSourceCard(
                icon = R.drawable.ic_cloud,
                name = stringResource(R.string.source_drive),
                detail = stringResource(R.string.source_drive_body),
                onClick = actions.onDrive,
                modifier = card.testTag(AddTags.DRIVE),
            )
            BvSourceCard(
                icon = R.drawable.ic_smartphone,
                name = stringResource(R.string.source_phone),
                detail = stringResource(R.string.source_phone_body),
                onClick = actions.onPhone,
                modifier = card.testTag(AddTags.PHONE),
            )
        }
    }
}

private fun LazyListScope.uploads(uploads: List<FileUpload>, onClear: () -> Unit) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(R.string.uploads), Modifier.weight(1f))
            if (uploads.any { !it.isActive }) TextButton(onClick = onClear) { Text(stringResource(R.string.uploads_clear)) }
        }
    }
    if (uploads.any { it.isActive }) item { Detail(stringResource(R.string.uploads_keep_open)) }
    items(uploads, key = { "upload-${it.id}" }) { upload ->
        Column(
            Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
        ) {
            Text(upload.name.ifEmpty { stringResource(R.string.upload_unnamed) }, style = MaterialTheme.typography.bodyLarge)
            BvStatusChip(upload.state)
            (upload.state as? FileUpload.State.Failed)?.let {
                Text(
                    it.why.explanation(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FileUpload.Problem.explanation(): String = when (this) {
    FileUpload.Problem.Unsupported -> stringResource(R.string.upload_unsupported)
    FileUpload.Problem.TooLarge -> stringResource(R.string.upload_too_large)
    FileUpload.Problem.Unreadable -> stringResource(R.string.upload_unreadable)
    is FileUpload.Problem.Server -> error.message()
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = modifier
        .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m)
        .semantics { heading() },
)

@Composable
private fun Detail(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
)

@Preview
@Composable
private fun DownloadsPreview() {
    val downloads = DownloadStage.entries.mapIndexed { i, stage -> Download(i.toLong(), DownloadSource.Soulseek, null, "Solar Drift", stage) }
    BvTheme { AddScreen(AddUiState(downloads = downloads), "", AddActions()) }
}

@Preview
@Composable
private fun ResultsPreview() {
    val videos = listOf(Video("a", "Solar Drift (Extended Mix)", "Label", 372.0), Video("b", "Solar Drift", "Fan", 201.0))
    BvTheme { AddScreen(AddUiState(SearchState.Found(videos), setOf("a"), youTubeOpen = true), "solar drift", AddActions()) }
}
