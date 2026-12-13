package com.beatvault.app.ui.soulseek

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvActionButton
import com.beatvault.app.ui.components.BvConfidenceChip
import com.beatvault.app.ui.components.BvEmptyState
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvNotAsAskedChip
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.components.BvPlaylistSheet
import com.beatvault.app.ui.components.BvQueueChip
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.components.BvStatusChip
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.soulseek.Confidence
import com.beatvault.core.soulseek.FoundTrack
import com.beatvault.core.soulseek.RecentSearch
import com.beatvault.core.soulseek.SearchMode
import com.beatvault.core.soulseek.SearchProblem
import com.beatvault.core.soulseek.SearchStep
import com.beatvault.core.soulseek.SoulseekSearch

object SoulseekTags {
    const val PROMPT = "soulseek.prompt"
    const val SEARCH = "soulseek.search"
    const val DOWNLOAD = "soulseek.download"
}

/** What the Soulseek screen can ask for. */
class SoulseekActions(
    val onBack: () -> Unit = {},
    val onPromptChange: (String) -> Unit = {},
    val onModeChange: (SearchMode) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onOpen: (RecentSearch) -> Unit = {},
    val onLeave: () -> Unit = {},
    val onUseWords: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onToggle: (Int) -> Unit = {},
    val onDownload: (Playlist?) -> Unit = {},
    val onDownloadToNew: (String) -> Unit = {},
)

@Composable
fun SoulseekRoute(
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: SoulseekViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() }
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown, onOpenDownloads)
    SoulseekScreen(
        state = state,
        prompt = prompt,
        actions = remember(viewModel, onBack) {
            SoulseekActions(
                onBack = onBack,
                onPromptChange = viewModel::onPromptChange,
                onModeChange = viewModel::onModeChange,
                onSearch = viewModel::onSearch,
                onOpen = viewModel::onOpen,
                onLeave = viewModel::onLeave,
                onUseWords = viewModel::onUseWords,
                onRetry = viewModel::onRetry,
                onToggle = viewModel::onToggle,
                onDownload = viewModel::onDownload,
                onDownloadToNew = viewModel::onDownloadToNew,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SoulseekScreen(
    state: SoulseekUiState,
    prompt: String,
    actions: SoulseekActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
) {
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    val onBack = if (state.isStart) actions.onBack else actions.onLeave
    BackHandler(enabled = !state.isStart, onBack = onBack)
    Scaffold(
        modifier = Modifier.imePadding(), // as in the Add screen
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.source_soulseek)) },
                navigationIcon = { BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack) },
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
                        modifier = Modifier.testTag(SoulseekTags.DOWNLOAD),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val search = state.search
            val error = state.error
            val problem = search?.problem
            when {
                state.isStart && error == AppError.NotSetUp -> BvEmptyState(
                    R.drawable.ic_people,
                    stringResource(R.string.soulseek_not_set_up),
                    stringResource(R.string.soulseek_not_set_up_body),
                )
                search == null && state.opening && error != null -> BvErrorState(error, actions.onRetry)
                problem != null -> Failed(problem, actions)
                else -> {
                    if (error != null) BvStaleBanner(error)
                    when {
                        state.isStart -> Start(state, prompt, actions)
                        search == null -> Running(prompt, emptyList())
                        search.running -> Running(search.prompt, search.steps)
                        else -> Found(search, state.selection, actions.onToggle)
                    }
                }
            }
        }
    }
    if (choosingPlaylist) {
        val close = { choosingPlaylist = false }
        BvPlaylistSheet(
            title = stringResource(R.string.add_choose_playlist),
            playlists = state.playlists,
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
private fun Start(state: SoulseekUiState, prompt: String, actions: SoulseekActions) {
    val described = state.mode == SearchMode.Described
    val examples = stringArrayResource(R.array.soulseek_examples)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating()) {
        item { Prompt(prompt, described, actions) }
        if (state.recent.isNotEmpty()) {
            item { Heading(stringResource(R.string.soulseek_recent)) }
            items(state.recent, key = { it.id }) { recent ->
                BvPlaylistCard(
                    name = recent.prompt,
                    detail = when {
                        recent.running -> stringResource(R.string.soulseek_running)
                        recent.failed -> stringResource(R.string.soulseek_failed)
                        else -> pluralStringResource(R.plurals.soulseek_candidates, recent.trackCount, recent.trackCount)
                    },
                    icon = R.drawable.ic_search,
                    onClick = { actions.onOpen(recent) },
                )
            }
        } else if (described) {
            item { Heading(stringResource(R.string.soulseek_examples)) }
            items(examples) { example ->
                BvPlaylistCard(name = example, detail = null, icon = R.drawable.ic_edit, onClick = { actions.onPromptChange(example) })
            }
        }
    }
}

@Composable
private fun Prompt(prompt: String, described: Boolean, actions: SoulseekActions) {
    val focus = LocalFocusManager.current
    Column(
        Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            FilterChip(
                selected = described,
                onClick = { actions.onModeChange(SearchMode.Described) },
                label = { Text(stringResource(R.string.soulseek_described)) },
            )
            FilterChip(
                selected = !described,
                onClick = { actions.onModeChange(SearchMode.Words) },
                label = { Text(stringResource(R.string.soulseek_words)) },
            )
        }
        OutlinedTextField(
            value = prompt,
            onValueChange = actions.onPromptChange,
            label = { Text(stringResource(if (described) R.string.soulseek_prompt else R.string.soulseek_words_prompt)) },
            minLines = if (described) 3 else 1,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().testTag(SoulseekTags.PROMPT),
        )
        Button(
            onClick = {
                focus.clearFocus()
                actions.onSearch()
            },
            enabled = prompt.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = BvTheme.spacing.touchTarget).testTag(SoulseekTags.SEARCH),
        ) { Text(stringResource(R.string.soulseek_search)) }
        Detail(stringResource(if (described) R.string.soulseek_why else R.string.soulseek_words_why))
    }
}

/** The searches as they are made, so that the wait explains itself. */
@Composable
private fun Running(prompt: String, steps: List<SearchStep>) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating()) {
        item { Heading(prompt) }
        items(steps) { Step(it) }
        item {
            Column(
                Modifier.padding(BvTheme.spacing.l).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
            ) {
                if (steps.all { it.files != null }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
                    ) {
                        CircularProgressIndicator(Modifier.size(BvTheme.spacing.xl))
                        Text(
                            stringResource(if (steps.isEmpty()) R.string.soulseek_thinking else R.string.soulseek_judging),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                Detail(stringResource(R.string.soulseek_can_leave))
            }
        }
    }
}

@Composable
private fun Step(step: SearchStep) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        val files = step.files
        if (files == null) {
            CircularProgressIndicator(Modifier.size(BvTheme.spacing.xl))
        } else {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Text(step.query, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (files != null) {
            Text(
                pluralStringResource(R.plurals.soulseek_files, files, files),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Failed(problem: SearchProblem, actions: SoulseekActions) {
    val withoutModel = problem == SearchProblem.BudgetSpent || problem == SearchProblem.ModelUnavailable
    BvEmptyState(
        icon = R.drawable.ic_cloud_off,
        title = stringResource(R.string.soulseek_failed),
        body = stringResource(
            when (problem) {
                SearchProblem.SoulseekOffline -> R.string.soulseek_problem_offline
                SearchProblem.BudgetSpent -> R.string.soulseek_problem_budget
                SearchProblem.ModelUnavailable -> R.string.soulseek_problem_model
                SearchProblem.Other -> R.string.soulseek_problem_other
            },
        ),
        actionLabel = stringResource(if (withoutModel) R.string.soulseek_use_words else R.string.action_retry),
        onAction = if (withoutModel) actions.onUseWords else actions.onSearch,
    )
}

@Composable
private fun Found(search: SoulseekSearch, selection: Set<Int>, onToggle: (Int) -> Unit) {
    val reply = search.reply
    LazyColumn(Modifier.fillMaxSize(), contentPadding = belowFloating(button = true)) {
        item { Heading(search.prompt) }
        if (reply != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
                ) { Text(reply, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(BvTheme.spacing.l)) }
            }
        }
        if (search.tracks.isEmpty()) {
            item {
                Heading(stringResource(R.string.soulseek_nothing))
                Detail(stringResource(R.string.soulseek_nothing_body), Modifier.padding(horizontal = BvTheme.spacing.l))
            }
        }
        items(search.tracks, key = { it.id }) { track ->
            TrackOption(track, selected = track.id in selection, onToggle = { onToggle(track.id) })
        }
    }
}

@Composable
private fun TrackOption(track: FoundTrack, selected: Boolean, onToggle: () -> Unit) {
    val note = track.note
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .toggleable(value = selected, enabled = track.canBeChosen, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
            Text(track.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(
                    listOfNotNull(track.format.uppercase(), track.kbps).joinToString(" "),
                    track.durationSecs?.let(::formatDuration),
                    pluralStringResource(R.plurals.soulseek_users, track.sources, track.sources),
                ).joinToString(" · "),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
            ) {
                val download = track.download
                if (download != null) {
                    BvStatusChip(download)
                } else {
                    track.confidence?.let { BvConfidenceChip(it) }
                    if (!track.meetsRequest) BvNotAsAskedChip()
                    if (!track.availableNow) BvQueueChip()
                }
            }
        }
        if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Heading(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m).semantics { heading() },
)

@Composable
private fun Detail(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier,
)

@Preview
@Preview(fontScale = 2f)
@Composable
private fun FoundPreview() {
    val search = SoulseekSearch(
        1, "Un tema de Colombo con un remix de Yellowstone", SearchMode.Described, running = false, reply = "Es «Vertigo».",
        tracks = listOf(
            FoundTrack(1, "Vertigo", "Colombo", "Yellowstone Remix", null, Confidence.High, true, "mp3", 320, 372.0, 14_900_000, 5),
            FoundTrack(2, "Vertigo", "Colombo", null, "Es el original", Confidence.Low, false, "mp3", 192, 348.0, 8_000_000, 1, false),
        ),
    )
    BvTheme { SoulseekScreen(SoulseekUiState(search = search, selection = setOf(1)), "", SoulseekActions()) }
}

@Preview
@Composable
private fun StartPreview() {
    BvTheme { SoulseekScreen(SoulseekUiState(), "", SoulseekActions()) }
}
