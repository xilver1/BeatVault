package com.beatvault.app.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.beatvault.app.ui.common.dayTitle
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.components.BvSelectionBar
import com.beatvault.app.ui.files.BvExportFilesButton
import com.beatvault.app.ui.files.ExportFilesActions
import com.beatvault.app.ui.files.ExportFilesState
import com.beatvault.app.ui.components.BvSortChip
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvTrackRow
import com.beatvault.app.ui.components.previewTracks
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Track
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.library.TrackSort
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

object LibraryTags {
    const val SEARCH = "library.search"
    const val LIST = "library.list"
}

/** What the library screen can ask for. */
class LibraryActions(
    val onQueryChange: (String) -> Unit = {},
    val onSortChange: (TrackSort) -> Unit = {},
    val onOnlyUnanalyzedChange: (Boolean) -> Unit = {},
    val onOnlyRecentChange: (Boolean) -> Unit = {},
    val onHighlightShown: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onPlay: (String) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onAddSelectionTo: (String) -> Unit = {},
    val export: ExportFilesActions = ExportFilesActions(),
)

@Composable
fun LibraryRoute(
    bottomBar: @Composable () -> Unit,
    accountMenu: @Composable () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val exportFiles by viewModel.exportFiles.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    LibraryScreen(
        state = state,
        filter = filter,
        actions = remember(viewModel) {
            LibraryActions(
                onQueryChange = viewModel::onQueryChange,
                onSortChange = viewModel::onSortChange,
                onOnlyUnanalyzedChange = viewModel::onOnlyUnanalyzedChange,
                onOnlyRecentChange = viewModel::onOnlyRecentChange,
                onHighlightShown = viewModel::onHighlightShown,
                onRefresh = viewModel::onRefresh,
                onPlay = viewModel::onPlay,
                onToggle = viewModel::onToggle,
                onClearSelection = viewModel::onClearSelection,
                onAddSelectionTo = viewModel::onAddSelectionTo,
                export = ExportFilesActions(
                    onShare = viewModel::onShareSelection,
                    onSave = viewModel::onSaveSelection,
                    onCancelShare = viewModel::onCancelShare,
                    onShared = viewModel::onShared,
                ),
            )
        },
        exportFiles = exportFiles,
        snackbar = snackbar,
        bottomBar = bottomBar,
        accountMenu = accountMenu,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    filter: TrackFilter,
    actions: LibraryActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    accountMenu: @Composable () -> Unit = {},
    exportFiles: ExportFilesState = ExportFilesState(),
) {
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            if (state.selection.isEmpty()) {
                TopAppBar(title = { Title(state.tracks?.size) }, actions = { accountMenu() })
            } else {
                BvSelectionBar(state.selection.size, actions.onClearSelection) {
                    BvIconButton(R.drawable.ic_playlist_add, stringResource(R.string.action_add_to_playlist)) {
                        choosingPlaylist = true
                    }
                    BvExportFilesButton(state.selection.size, exportFiles, actions.export)
                }
            }
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { BvFloating() },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            BvSearchField(
                query = filter.query,
                onQueryChange = actions.onQueryChange,
                placeholder = stringResource(R.string.library_search),
                modifier = Modifier.testTag(LibraryTags.SEARCH),
            )
            FilterRow(filter, actions)
            PullToRefreshBox(
                isRefreshing = state.sync.running && state.sync.requestedByUser,
                onRefresh = actions.onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                LibraryContent(state, filter, actions)
            }
        }
    }
    if (choosingPlaylist) {
        val addTo = { name: String ->
            choosingPlaylist = false
            actions.onAddSelectionTo(name)
        }
        BvPlaylistSheet(
            title = stringResource(R.string.action_add_to_playlist),
            playlists = state.playlists,
            onChoose = { addTo(it.name) },
            onCreate = addTo,
            onDismiss = { choosingPlaylist = false },
        )
    }
}

/** A track, or the day those below it were added. */
sealed interface LibraryRow {
    val key: String

    data class Day(val date: LocalDate) : LibraryRow {
        override val key get() = "day-$date"
    }

    data class Song(val track: Track) : LibraryRow {
        override val key get() = track.hash
    }
}

/** With the days between the [tracks] when they are in that order. */
fun libraryRows(tracks: List<Track>, sort: TrackSort, zone: ZoneId = ZoneId.systemDefault()): List<LibraryRow> {
    if (sort != TrackSort.Newest) return tracks.map(LibraryRow::Song)
    return tracks.groupBy { it.addedAt.atZone(zone).toLocalDate() }
        .flatMap { (day, added) -> listOf(LibraryRow.Day(day)) + added.map(LibraryRow::Song) }
}

private val HIGHLIGHT_FOR = 4.seconds

@Composable
private fun LibraryContent(state: LibraryUiState, filter: TrackFilter, actions: LibraryActions) {
    val tracks = state.tracks
    val error = state.sync.error
    val filtering = filter.query.isNotBlank() || filter.onlyUnanalyzed || filter.onlyRecent
    when {
        tracks == null -> BvLoading()
        tracks.isNotEmpty() -> Column {
            if (error != null) BvStaleBanner(error)
            // A new order or search starts from the top; a refresh stays put. Tied to the
            // filter the tracks came from, or the list would hold on to its old position.
            val list = rememberSaveable(state.appliedFilter, saver = LazyListState.Saver) { LazyListState() }
            // Read from the top, the list stays there, so a track just downloaded shows
            // instead of slipping in above the first visible one.
            SideEffect {
                if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
            }
            val rows = remember(tracks, state.appliedFilter.sort) { libraryRows(tracks, state.appliedFilter.sort) }
            val highlightedRow = if (state.highlighted == null) -1 else rows.indexOfFirst { (it as? LibraryRow.Song)?.track?.hash == state.highlighted }
            LaunchedEffect(state.highlighted, highlightedRow >= 0) {
                if (highlightedRow < 0) return@LaunchedEffect
                // With the one above in sight, which may be the day.
                list.scrollToItem((highlightedRow - 1).coerceAtLeast(0))
                delay(HIGHLIGHT_FOR)
                actions.onHighlightShown()
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag(LibraryTags.LIST), contentPadding = belowFloating()) {
                items(rows, key = { it.key }, contentType = { it::class }) { row ->
                    when (row) {
                        is LibraryRow.Day -> Text(
                            dayTitle(row.date),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(start = BvTheme.spacing.l, end = BvTheme.spacing.l, top = BvTheme.spacing.m, bottom = BvTheme.spacing.xs)
                                .semantics { heading() },
                        )
                        is LibraryRow.Song -> {
                            val track = row.track
                            BvTrackRow(
                                track = track,
                                selected = track.hash in state.selection,
                                selecting = state.selection.isNotEmpty(),
                                playing = track.hash == state.playing,
                                onPlay = { actions.onPlay(track.hash) },
                                onToggle = { actions.onToggle(track.hash) },
                                highlighted = track.hash == state.highlighted,
                            )
                        }
                    }
                }
            }
        }
        filtering -> BvEmptyState(
            R.drawable.ic_search,
            stringResource(R.string.library_no_results),
            stringResource(R.string.library_no_results_body),
        )
        state.sync.running -> BvLoading()
        error != null -> BvErrorState(error, actions.onRefresh)
        else -> BvEmptyState(
            R.drawable.ic_library_music,
            stringResource(R.string.library_empty),
            stringResource(R.string.library_empty_body),
        )
    }
}

/** With how many tracks are listed. */
@Composable
private fun Title(count: Int?) {
    Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
        Text(stringResource(R.string.library_title), Modifier.alignByBaseline())
        if (count != null) {
            Text(
                pluralStringResource(R.plurals.track_count, count, count),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

@Composable
private fun FilterRow(filter: TrackFilter, actions: LibraryActions) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
    ) {
        BvSortChip(filter.sort, TrackSort.entries, { stringResource(it.label()) }, actions.onSortChange)
        FilterChip(
            selected = filter.onlyRecent,
            onClick = { actions.onOnlyRecentChange(!filter.onlyRecent) },
            label = { Text(stringResource(R.string.library_only_recent, TrackFilter.RECENT_DAYS)) },
        )
        FilterChip(
            selected = filter.onlyUnanalyzed,
            onClick = { actions.onOnlyUnanalyzedChange(!filter.onlyUnanalyzed) },
            label = { Text(stringResource(R.string.library_only_unanalyzed)) },
        )
    }
}

private fun TrackSort.label(): Int = when (this) {
    TrackSort.Newest -> R.string.sort_newest
    TrackSort.Title -> R.string.sort_title
    TrackSort.Bpm -> R.string.sort_bpm
}

@Preview
@Composable
private fun LibraryPreview() {
    BvTheme { LibraryScreen(LibraryUiState(previewTracks), TrackFilter(), LibraryActions()) }
}

@Preview
@Composable
private fun LibraryEmptyPreview() {
    BvTheme { LibraryScreen(LibraryUiState(emptyList()), TrackFilter(), LibraryActions()) }
}
