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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.components.BvSourceCard
import com.beatvault.app.ui.components.BvVideoRow
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.youtube.Video

object AddTags {
    const val SEARCH = "add.search"
    const val DOWNLOAD = "add.download"
    const val YOUTUBE = "add.youtube"
    const val SOULSEEK = "add.soulseek"
    const val DRIVE = "add.drive"
    const val PHONE = "add.phone"
    const val SPOTIFY = "add.spotify"
    const val SOUNDCLOUD = "add.soundcloud"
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
    /** The user's account and playlists. */
    val onOpenYouTubeAccount: () -> Unit = {},
    val onYouTube: () -> Unit = {},
    val onCloseYouTube: () -> Unit = {},
    val onSoulseek: () -> Unit = {},
    /** Imports a playlist, choosing YouTube or Soulseek for each track. */
    val onSpotify: () -> Unit = {},
    /** The user's likes, playlists and search, with their own account. */
    val onSoundCloud: () -> Unit = {},
    val onDrive: () -> Unit = {},
    val onPhone: () -> Unit = {},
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
    onImportSpotify: (String) -> Unit,
    onOpenSpotify: () -> Unit,
    /** SoundCloud, open at a link if there is one. */
    onOpenSoundCloud: (String) -> Unit,
    onOpenDownloads: () -> Unit,
    bottomBar: @Composable () -> Unit,
    accountMenu: @Composable () -> Unit,
    viewModel: AddViewModel = hiltViewModel(),
) {
    val soundCloudLink by viewModel.soundCloudLink.collectAsStateWithLifecycle()
    LaunchedEffect(soundCloudLink) {
        soundCloudLink?.let {
            onOpenSoundCloud(it)
            viewModel.onSoundCloudOpened()
        }
    }
    val spotifyImport by viewModel.spotifyImport.collectAsStateWithLifecycle()
    LaunchedEffect(spotifyImport) {
        spotifyImport?.let {
            onImportSpotify(it)
            viewModel.onSpotifyImportOpened()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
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
    UiMessageEffect(message, snackbar, viewModel::onMessageShown, onOpenDownloads)
    AddScreen(
        state = state,
        query = query,
        actions = remember(viewModel, onOpenYouTubeAccount, onOpenSoulseek, onOpenSpotify, onOpenSoundCloud) {
            AddActions(
                onQueryChange = viewModel::onQueryChange,
                onSearch = viewModel::onSearch,
                onLeaveSearch = viewModel::onLeaveSearch,
                onToggle = viewModel::onToggle,
                onToggleAll = viewModel::onToggleAll,
                onDownload = viewModel::onDownload,
                onDownloadToNew = viewModel::onDownloadToNew,
                onOpenYouTubeAccount = onOpenYouTubeAccount,
                onYouTube = viewModel::onOpenYouTube,
                onCloseYouTube = viewModel::onCloseYouTube,
                onSoulseek = onOpenSoulseek,
                onSpotify = onOpenSpotify,
                onSoundCloud = { onOpenSoundCloud("") },
                onDrive = {
                    try {
                        drive.launch(AUDIO)
                    } catch (_: ActivityNotFoundException) {
                        phone.launch(AUDIO)
                    }
                },
                onPhone = { phone.launch(AUDIO) },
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
            onOpenDownloads() // to see how they go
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
            BvFloating {
                if (state.selection.isNotEmpty()) {
                    BvActionButton(
                        icon = R.drawable.ic_download,
                        label = pluralStringResource(R.plurals.add_download, state.selection.size, state.selection.size),
                        onClick = { choosingPlaylist = true },
                        busy = state.submitting,
                        modifier = Modifier.testTag(AddTags.DOWNLOAD),
                    )
                }
            }
        },
    ) { padding ->
        if (!state.youTubeOpen) {
            Sources(actions, Modifier.padding(padding))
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
    LazyColumn(Modifier.fillMaxSize().padding(top = BvTheme.spacing.s), contentPadding = belowFloating(button = true)) {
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

@Composable
private fun Sources(actions: AddActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = BvTheme.spacing.l)) {
        Text(
            stringResource(R.string.add_sources),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m)
                .semantics { heading() },
        )
        SourceCards(actions)
    }
}

/** Two by two, each as tall as the other in its row. */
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
                icon = R.drawable.ic_queue_music,
                name = stringResource(R.string.source_spotify),
                detail = stringResource(R.string.source_spotify_body),
                onClick = actions.onSpotify,
                modifier = card.testTag(AddTags.SPOTIFY),
            )
        }
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
            val card = Modifier.weight(1f).fillMaxHeight()
            BvSourceCard(
                icon = R.drawable.ic_people,
                name = stringResource(R.string.source_soulseek),
                detail = stringResource(R.string.source_soulseek_body),
                onClick = actions.onSoulseek,
                modifier = card.testTag(AddTags.SOULSEEK),
            )
            BvSourceCard(
                icon = R.drawable.ic_cloud,
                name = stringResource(R.string.source_drive),
                detail = stringResource(R.string.source_drive_body),
                onClick = actions.onDrive,
                modifier = card.testTag(AddTags.DRIVE),
            )
        }
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
            val card = Modifier.weight(1f).fillMaxHeight()
            BvSourceCard(
                icon = R.drawable.ic_graphic_eq,
                name = stringResource(R.string.source_soundcloud),
                detail = stringResource(R.string.source_soundcloud_body),
                onClick = actions.onSoundCloud,
                modifier = card.testTag(AddTags.SOUNDCLOUD),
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

@Composable
private fun Detail(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
)

@Preview
@Composable
private fun SourcesPreview() {
    BvTheme { AddScreen(AddUiState(), "", AddActions()) }
}

@Preview
@Composable
private fun ResultsPreview() {
    val videos = listOf(Video("a", "Solar Drift (Extended Mix)", "Label", 372.0), Video("b", "Solar Drift", "Fan", 201.0))
    BvTheme { AddScreen(AddUiState(SearchState.Found(videos), setOf("a"), youTubeOpen = true), "solar drift", AddActions()) }
}
