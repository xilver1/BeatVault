package com.beatvault.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import com.beatvault.app.ui.common.formatDay
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.components.BvDownloadRow
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvSortChip
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvStatusChip
import com.beatvault.app.ui.components.label
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.upload.FileUpload
import java.time.Instant
import java.time.LocalDate

object DownloadsTags {
    const val LIST = "downloads.list"
}

/** What the downloads screen can ask for. */
class DownloadsActions(
    val onOrderChange: (DownloadOrder) -> Unit = {},
    val onRetry: (Download) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onClearUploads: () -> Unit = {},
    /** The user's account, for what YouTube won't give without it. */
    val onOpenYouTubeAccount: () -> Unit = {},
    val onAdd: () -> Unit = {},
)

@Composable
fun DownloadsRoute(
    onOpenYouTubeAccount: () -> Unit,
    onAdd: () -> Unit,
    bottomBar: @Composable () -> Unit,
    accountMenu: @Composable () -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() }
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    DownloadsScreen(
        state = state,
        actions = remember(viewModel, onOpenYouTubeAccount, onAdd) {
            DownloadsActions(
                onOrderChange = viewModel::onOrderChange,
                onRetry = viewModel::onRetry,
                onRefresh = viewModel::onRefresh,
                onClearUploads = viewModel::onClearUploads,
                onOpenYouTubeAccount = onOpenYouTubeAccount,
                onAdd = onAdd,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
        accountMenu = accountMenu,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    state: DownloadsUiState,
    actions: DownloadsActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    accountMenu: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.downloads_title)) }, actions = { accountMenu() }) },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (!state.downloads.isNullOrEmpty()) {
                Row(Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.xs)) {
                    BvSortChip(state.order, DownloadOrder.entries, { stringResource(it.label()) }, actions.onOrderChange)
                }
            }
            PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = actions.onRefresh, modifier = Modifier.fillMaxSize()) {
                if (state.downloads?.isEmpty() == true && state.uploads.isEmpty() && state.error == null) {
                    BvEmptyState(
                        R.drawable.ic_download,
                        stringResource(R.string.downloads_empty),
                        stringResource(R.string.downloads_empty_body),
                        actionLabel = stringResource(R.string.add_title),
                        onAction = actions.onAdd,
                    )
                } else {
                    Transfers(state, actions)
                }
            }
        }
    }
}

@Composable
private fun Transfers(state: DownloadsUiState, actions: DownloadsActions) {
    val downloads = state.downloads
    val groups = remember(downloads, state.order) { arrange(downloads.orEmpty(), state.order) }
    // As in the library: a new order starts from the top, and read from the top it stays there.
    val list = rememberSaveable(state.order, saver = LazyListState.Saver) { LazyListState() }
    SideEffect {
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
    }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().testTag(DownloadsTags.LIST),
        contentPadding = PaddingValues(bottom = BvTheme.spacing.l),
    ) {
        if (state.error != null) item { BvStaleBanner(state.error) }
        if (state.uploads.isNotEmpty()) uploads(state.uploads, actions.onClearUploads)
        if (downloads == null && state.error == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l)) }
        }
        for ((group, inIt) in groups) {
            if (group != DownloadGroup.All) item { Heading(group.title()) }
            items(inIt, key = { it.jobId }) {
                BvDownloadRow(it, onRetry = { actions.onRetry(it) }, onConnect = actions.onOpenYouTubeAccount)
            }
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
    if (uploads.any { it.isActive }) {
        item {
            Text(
                stringResource(R.string.uploads_keep_open),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            )
        }
    }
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
private fun DownloadGroup.title(): String = when (this) {
    DownloadGroup.Active -> stringResource(R.string.downloads_active)
    is DownloadGroup.Day -> when (date) {
        LocalDate.now() -> stringResource(R.string.downloads_today)
        LocalDate.now().minusDays(1) -> stringResource(R.string.downloads_yesterday)
        else -> formatDay(date)
    }
    is DownloadGroup.From -> stringResource(source.label())
    DownloadGroup.Failed -> stringResource(R.string.downloads_failed)
    DownloadGroup.NotAnalyzed -> stringResource(R.string.downloads_not_analyzed)
    DownloadGroup.Analyzed -> stringResource(R.string.downloads_analyzed)
    DownloadGroup.All -> ""
}

private fun DownloadOrder.label(): Int = when (this) {
    DownloadOrder.Day -> R.string.downloads_sort_day
    DownloadOrder.Source -> R.string.downloads_sort_source
    DownloadOrder.Size -> R.string.downloads_sort_size
    DownloadOrder.Stage -> R.string.downloads_sort_stage
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = modifier
        .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m)
        .semantics { heading() },
)

@Preview
@Composable
private fun DownloadsPreview() {
    val downloads = DownloadStage.entries.mapIndexed { i, stage ->
        Download(i.toLong(), DownloadSource.Soulseek, null, "Solar Drift", stage, Instant.EPOCH)
    }
    BvTheme { DownloadsScreen(DownloadsUiState(downloads, order = DownloadOrder.Stage), DownloadsActions()) }
}
