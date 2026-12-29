package com.beatvault.app.ui.soundcloud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvOwnedChip
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.components.BvSoundCloudChip
import com.beatvault.app.ui.components.BvStatusChip
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.soundcloud.SoundCloudPlaylist
import com.beatvault.core.soundcloud.SoundCloudQuality
import com.beatvault.core.soundcloud.SoundCloudTrack

object SoundCloudTags {
    const val SIGN_IN = "soundcloud.signin"
    const val SEARCH = "soundcloud.search"
    const val DOWNLOAD = "soundcloud.download"
    const val SIGN_OUT = "soundcloud.signout"
    const val TRACK = "soundcloud.track"
}

/** What the SoundCloud screen can ask for. */
class SoundCloudActions(
    val onBack: () -> Unit = {},
    val onSession: (String) -> Unit = {},
    val onRetryCheck: () -> Unit = {},
    val onSignOut: () -> Unit = {},
    val onTab: (SoundCloudTab) -> Unit = {},
    val onMoreLikes: () -> Unit = {},
    val onLoadPlaylists: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onMoreResults: () -> Unit = {},
    val onOpen: (SoundCloudPlaylist) -> Unit = {},
    val onRetryOpen: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onToggle: (SoundCloudTrack) -> Unit = {},
    val onToggleAll: () -> Unit = {},
    val onDownload: (Playlist?) -> Unit = {},
    val onDownloadToNew: (String) -> Unit = {},
)

@Composable
fun SoundCloudRoute(
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: SoundCloudViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown, onOpenDownloads)
    SoundCloudScreen(
        state = state,
        query = query,
        actions = remember(viewModel, onBack) {
            SoundCloudActions(
                onBack = onBack,
                onSession = viewModel::onSignedIn,
                onRetryCheck = viewModel::check,
                onSignOut = { viewModel.onSignOut(done = onBack) },
                onTab = viewModel::onTab,
                onMoreLikes = viewModel::onMoreLikes,
                onLoadPlaylists = viewModel::onLoadPlaylists,
                onQueryChange = viewModel::onQueryChange,
                onSearch = viewModel::onSearch,
                onMoreResults = viewModel::onMoreResults,
                onOpen = viewModel::onOpen,
                onRetryOpen = viewModel::onRetryOpen,
                onClose = viewModel::onClose,
                onToggle = viewModel::onToggle,
                onToggleAll = viewModel::onToggleAll,
                onDownload = viewModel::onDownload,
                onDownloadToNew = viewModel::onDownloadToNew,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundCloudScreen(
    state: SoundCloudUiState,
    query: String,
    actions: SoundCloudActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
) {
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    val ready = state.account == SoundCloudAccount.Ready
    BackHandler(enabled = ready && state.opened != null, onBack = actions.onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.source_soundcloud)) },
                navigationIcon = {
                    val back = if (ready && state.opened != null) actions.onClose else actions.onBack
                    BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), back)
                },
                actions = {
                    if (ready) {
                        IconButton(onClick = actions.onSignOut, modifier = Modifier.testTag(SoundCloudTags.SIGN_OUT)) {
                            Icon(painterResource(R.drawable.ic_logout), contentDescription = stringResource(R.string.soundcloud_sign_out))
                        }
                    }
                },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            BvFloating {
                if (ready && state.selection.isNotEmpty()) {
                    BvActionButton(
                        icon = R.drawable.ic_download,
                        label = pluralStringResource(R.plurals.add_download, state.selection.size, state.selection.size),
                        onClick = { choosingPlaylist = true },
                        busy = state.submitting,
                        modifier = Modifier.testTag(SoundCloudTags.DOWNLOAD),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (val account = state.account) {
                SoundCloudAccount.Checking, SoundCloudAccount.Saving -> BvLoading()
                is SoundCloudAccount.Failed -> BvErrorState(account.error, onRetry = actions.onRetryCheck)
                is SoundCloudAccount.SigningIn -> SoundCloudSignIn(account.expired, actions.onSession, actions.onBack)
                SoundCloudAccount.Ready -> Signed(state, query, actions)
            }
        }
    }
    if (choosingPlaylist) {
        val close = { choosingPlaylist = false }
        BvPlaylistSheet(
            title = stringResource(R.string.add_choose_playlist),
            playlists = state.libraryPlaylists,
            suggestedName = state.opened?.title.orEmpty(),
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
private fun Signed(state: SoundCloudUiState, query: String, actions: SoundCloudActions) {
    val opened = state.opened
    if (opened != null) return OpenedList(opened, state, actions)
    Column {
        PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
            SoundCloudTab.entries.forEach { tab ->
                Tab(selected = state.tab == tab, onClick = { actions.onTab(tab) }, text = { Text(stringResource(tab.label())) })
            }
        }
        when (state.tab) {
            SoundCloudTab.Likes -> Tracks(
                state.likes,
                state,
                actions,
                onMore = actions.onMoreLikes,
                empty = { BvEmptyState(R.drawable.ic_queue_music, stringResource(R.string.soundcloud_no_likes), stringResource(R.string.soundcloud_no_likes_body)) },
            )
            SoundCloudTab.Playlists -> Playlists(state, actions)
            SoundCloudTab.Search -> Column {
                BvSearchField(
                    query = query,
                    onQueryChange = actions.onQueryChange,
                    placeholder = stringResource(R.string.soundcloud_search),
                    onSearch = actions.onSearch,
                    modifier = Modifier.testTag(SoundCloudTags.SEARCH),
                )
                if (state.searched == null) {
                    Detail(stringResource(R.string.soundcloud_search_hint))
                } else {
                    Tracks(
                        state.search,
                        state,
                        actions,
                        onMore = actions.onMoreResults,
                        empty = { BvEmptyState(R.drawable.ic_search, stringResource(R.string.library_no_results), stringResource(R.string.soundcloud_no_results_body)) },
                        onRetry = actions.onSearch,
                    )
                }
            }
        }
    }
}

/** Tracks, a page at a time: the next is asked for on reaching the end. */
@Composable
private fun Tracks(
    listing: Listing,
    state: SoundCloudUiState,
    actions: SoundCloudActions,
    onMore: () -> Unit,
    empty: @Composable () -> Unit,
    onRetry: () -> Unit = onMore,
) {
    val tracks = listing.tracks
    when {
        tracks == null && listing.error != null -> return BvErrorState(listing.error, onRetry = onRetry)
        tracks == null -> return BvLoading()
        tracks.isEmpty() && !listing.loading -> return empty()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating(button = true)) {
        item { Legend(tracks.orEmpty(), state, actions.onToggleAll) }
        trackRows(tracks.orEmpty(), state, actions)
        item {
            when {
                listing.error != null -> TextButton(onClick = onMore, modifier = Modifier.padding(horizontal = BvTheme.spacing.l)) {
                    Text(stringResource(R.string.soundcloud_more_failed))
                }
                listing.loading -> Box(Modifier.fillMaxWidth().padding(BvTheme.spacing.m), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(BvTheme.spacing.xl))
                }
                listing.next != null -> LaunchedEffect(listing.next) { onMore() }
            }
        }
    }
}

private fun LazyListScope.trackRows(tracks: List<SoundCloudTrack>, state: SoundCloudUiState, actions: SoundCloudActions) {
    items(tracks, key = { it.url }) { track ->
        val focus = LocalFocusManager.current
        TrackRow(
            track,
            status = state.statusOf(track),
            selected = track.url in state.selection,
            onToggle = {
                focus.clearFocus() // done typing: make room for the results
                actions.onToggle(track)
            },
        )
    }
}

/** How many can be downloaded, and choosing them all at once. */
@Composable
private fun Legend(tracks: List<SoundCloudTrack>, state: SoundCloudUiState, onToggleAll: () -> Unit) {
    val available = tracks.count(state::canChoose)
    val originals = tracks.count { it.quality == SoundCloudQuality.Original && state.canChoose(it) }
    Row(Modifier.padding(start = BvTheme.spacing.l, end = BvTheme.spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Text(
            listOfNotNull(
                pluralStringResource(R.plurals.soundcloud_available, available, available),
                originals.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.soundcloud_originals, it, it) },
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

@Composable
private fun Playlists(state: SoundCloudUiState, actions: SoundCloudActions) {
    val playlists = state.playlists
    when {
        playlists == null && state.playlistsError != null -> return BvErrorState(state.playlistsError, onRetry = actions.onLoadPlaylists)
        playlists == null -> return BvLoading()
        playlists.isEmpty() -> return BvEmptyState(
            R.drawable.ic_queue_music,
            stringResource(R.string.soundcloud_no_playlists),
            stringResource(R.string.soundcloud_no_playlists_body),
        )
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating(button = false)) {
        SoundCloudPlaylist.Kind.entries.forEach { kind ->
            val ofKind = playlists.orEmpty().filter { it.kind == kind }
            if (ofKind.isEmpty()) return@forEach
            item(key = kind) {
                Text(
                    stringResource(kind.label()),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
                        .semantics { heading() },
                )
            }
            items(ofKind, key = { it.url }) { playlist ->
                BvPlaylistCard(
                    name = playlist.title,
                    detail = playlist.trackCount?.let { pluralStringResource(R.plurals.track_count, it, it) },
                    icon = R.drawable.ic_queue_music,
                    onClick = { actions.onOpen(playlist) },
                )
            }
        }
    }
}

@Composable
private fun OpenedList(opened: Opened, state: SoundCloudUiState, actions: SoundCloudActions) {
    val tracks = opened.tracks
    when {
        tracks == null && opened.error != null -> return when (opened.error) {
            AppError.NotFound -> BvEmptyState(
                R.drawable.ic_queue_music,
                stringResource(R.string.soundcloud_not_found),
                stringResource(R.string.soundcloud_not_found_body),
            )
            else -> BvErrorState(opened.error, onRetry = actions.onRetryOpen)
        }
        tracks == null -> return BvLoading()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating(button = true)) {
        item {
            Text(
                opened.title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
                    .semantics { heading() },
            )
        }
        item { Legend(tracks.orEmpty(), state, actions.onToggleAll) }
        trackRows(tracks.orEmpty(), state, actions)
    }
}

/**
 * A track and what downloading it would give. Only what can be downloaded can be
 * chosen; the rest says why not, and its author's own link, if there is one.
 */
@Composable
fun TrackRow(track: SoundCloudTrack, status: VideoStatus, selected: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val choosable = track.quality.downloadable && status == VideoStatus.New
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .toggleable(value = selected, enabled = choosable, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
            .testTag(SoundCloudTags.TRACK),
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        Artwork(track.artworkUrl, selected, Modifier.alpha(if (track.quality.downloadable) 1f else 0.5f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
            Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(track.durationSecs?.let(::formatDuration), track.artist).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
                when (status) {
                    VideoStatus.Downloading -> BvStatusChip(DownloadStage.Downloading)
                    VideoStatus.Owned -> BvOwnedChip()
                    VideoStatus.New -> BvSoundCloudChip(track.quality)
                }
            }
            val external = track.externalDownload
            if (external != null && status == VideoStatus.New) {
                val uris = LocalUriHandler.current
                TextButton(onClick = { runCatching { uris.openUri(external) } }) {
                    Text(stringResource(R.string.soundcloud_external_download))
                }
            }
        }
    }
}

/** From SoundCloud's image server, through Coil's own HTTP client: the app's would send it the session. */
@Composable
private fun Artwork(url: String?, selected: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.size(BvTheme.spacing.touchTargetLarge),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_library_music), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (url != null) {
                AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (selected) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun Detail(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m),
)

private fun SoundCloudTab.label(): Int = when (this) {
    SoundCloudTab.Likes -> R.string.soundcloud_likes
    SoundCloudTab.Playlists -> R.string.soundcloud_playlists
    SoundCloudTab.Search -> R.string.soundcloud_search_tab
}

private fun SoundCloudPlaylist.Kind.label(): Int = when (this) {
    SoundCloudPlaylist.Kind.Own -> R.string.soundcloud_playlists_own
    SoundCloudPlaylist.Kind.Liked -> R.string.soundcloud_playlists_liked
    SoundCloudPlaylist.Kind.ForYou -> R.string.soundcloud_playlists_for_you
}

@Preview
@Composable
private fun LikesPreview() {
    val tracks = listOf(
        SoundCloudTrack("https://soundcloud.com/a/1", "Solar Drift (Original Mix)", "Some Label", 372.0, quality = SoundCloudQuality.Original),
        SoundCloudTrack("https://soundcloud.com/a/2", "Night Bus", "Artist", 301.0, externalDownload = "https://example.com"),
        SoundCloudTrack("https://soundcloud.com/a/3", "Signed Single", "Major", 214.0, quality = SoundCloudQuality.Drm),
        SoundCloudTrack("https://soundcloud.com/a/4", "Go+ Only", "Major", 30.0, quality = SoundCloudQuality.Preview),
    )
    BvTheme {
        SoundCloudScreen(
            SoundCloudUiState(account = SoundCloudAccount.Ready, likes = Listing(tracks), selection = setOf("https://soundcloud.com/a/1")),
            "",
            SoundCloudActions(),
        )
    }
}
