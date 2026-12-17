package com.beatvault.app.ui.imports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.common.formatDay
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvPlayPauseButton
import com.beatvault.app.ui.components.BvStaleBanner
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.ImportDownload
import com.beatvault.core.imports.ImportTrack
import com.beatvault.core.imports.Lane
import com.beatvault.core.imports.Progress
import com.beatvault.core.imports.SoulseekOption
import com.beatvault.core.imports.YouTubeCandidate
import kotlin.math.abs
import kotlin.math.roundToInt

object ImportTags {
    const val LIST = "import_list"
    const val LINK = "import_link"
    const val TRACK = "import_track"
    const val YOUTUBE = "import_youtube"
    const val SOULSEEK = "import_soulseek"
    const val REVIEW = "import_review"
    const val CONFIRM = "import_confirm"
}

data class ImportActions(
    val onBack: () -> Unit = {},
    val onLinkChange: (String) -> Unit = {},
    val onStartLink: () -> Unit = {},
    val onOpenRecent: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onFilterChange: (ImportFilter) -> Unit = {},
    val onOpen: (Int) -> Unit = {},
    val onCloseDetail: () -> Unit = {},
    val onChoose: (Choice) -> Unit = {},
    val onSkip: (Int) -> Unit = {},
    val onReview: () -> Unit = {},
    val onCloseReview: () -> Unit = {},
    val onPlaylistNameChange: (String) -> Unit = {},
    val onConfirm: () -> Unit = {},
)

@Composable
fun ImportRoute(
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: ImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() }
    }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown, onOpenDownloads)
    ImportScreen(
        state = state,
        actions = remember(viewModel, onBack) {
            ImportActions(
                onBack = onBack,
                onLinkChange = viewModel::onLinkChange,
                onStartLink = viewModel::onStartLink,
                onOpenRecent = viewModel::onOpenRecent,
                onRetry = viewModel::onRetry,
                onFilterChange = viewModel::onFilterChange,
                onOpen = viewModel::onOpen,
                onCloseDetail = viewModel::onCloseDetail,
                onChoose = viewModel::onChoose,
                onSkip = viewModel::onSkip,
                onReview = viewModel::onReview,
                onCloseReview = viewModel::onCloseReview,
                onPlaylistNameChange = viewModel::onPlaylistNameChange,
                onConfirm = viewModel::onConfirm,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

/**
 * A Spotify playlist on its way in (milestone M18): YouTube and Soulseek searched
 * side by side, each track with its two options and the suggested one marked, and
 * nothing downloaded until the user confirms the plan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    state: ImportUiState,
    actions: ImportActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
) {
    val import = state.import
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                    }
                },
            )
        },
        bottomBar = {
            Column {
                if (import != null) PlanBar(state, actions.onReview)
                bottomBar()
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.choosing -> Start(state, actions)
                import == null && state.error != null -> BvErrorState(state.error, actions.onRetry)
                import == null -> Reading()
                else -> Tracks(state, actions)
            }
        }
    }
    val detail = state.detailTrack
    if (detail != null) Detail(detail, state, actions)
    if (state.reviewing && import != null) Review(state, actions)
}

/** A link to paste, or an import to go back to. */
@Composable
private fun Start(state: ImportUiState, actions: ImportActions) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(BvTheme.spacing.l), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                OutlinedTextField(
                    value = state.link,
                    onValueChange = actions.onLinkChange,
                    label = { Text(stringResource(R.string.import_link)) },
                    singleLine = true,
                    isError = state.linkInvalid,
                    supportingText = {
                        Text(stringResource(if (state.linkInvalid) R.string.import_link_invalid else R.string.import_link_hint))
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { actions.onStartLink() }),
                    modifier = Modifier.fillMaxWidth().testTag(ImportTags.LINK),
                )
                Button(
                    onClick = actions.onStartLink,
                    enabled = state.link.isNotBlank(),
                    modifier = Modifier.align(Alignment.End),
                ) { Text(stringResource(R.string.import_start)) }
            }
        }
        val recent = state.recent.orEmpty()
        if (recent.isNotEmpty()) {
            item { Group(stringResource(R.string.import_recent)) }
            items(recent, key = { it.id }) { import ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { actions.onOpenRecent(import.id) }
                        .heightIn(min = BvTheme.spacing.touchTarget)
                        .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
                ) {
                    Text(import.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        pluralStringResource(R.plurals.import_recent_detail, import.tracks, import.tracks, formatDay(import.createdAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Reading() {
    Column(
        Modifier.fillMaxSize().padding(BvTheme.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.import_reading), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Tracks(state: ImportUiState, actions: ImportActions) {
    val import = state.import ?: return
    LazyColumn(Modifier.fillMaxSize().testTag(ImportTags.LIST)) {
        if (state.error != null) item { BvStaleBanner(state.error) }
        item {
            Column(Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)) {
                Text(import.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(
                    pluralStringResource(R.plurals.import_from_spotify, import.tracks.size, import.tracks.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.heightIn(min = BvTheme.spacing.s))
                Searched(stringResource(R.string.source_youtube), import.youTube, R.string.import_youtube_good)
                import.soulseek?.let { Searched(stringResource(R.string.source_soulseek), it, R.string.import_soulseek_good) }
            }
        }
        item { Filters(state, actions.onFilterChange) }
        items(state.shown, key = { it.position }) { TrackRow(it, state.choiceFor(it), state.import.soulseek != null, actions) }
    }
}

/** How far one source's search has gone. */
@Composable
private fun Searched(source: String, progress: Progress, good: Int) {
    Column(Modifier.padding(vertical = BvTheme.spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(source, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.import_progress, progress.done, progress.of, stringResource(good, progress.good)),
                style = BvTheme.type.numericSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { if (progress.of == 0) 1f else progress.done.toFloat() / progress.of },
            modifier = Modifier.fillMaxWidth().padding(top = BvTheme.spacing.xs),
        )
    }
}

@Composable
private fun Filters(state: ImportUiState, onChange: (ImportFilter) -> Unit) {
    val count = mapOf(
        ImportFilter.All to (state.import?.tracks?.size ?: 0),
        ImportFilter.ToDecide to state.toDecide,
        ImportFilter.Owned to state.owned,
    )
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = BvTheme.spacing.l),
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
    ) {
        items(ImportFilter.entries) { filter ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { onChange(filter) },
                label = { Text(stringResource(filter.label(), count.getValue(filter))) },
            )
        }
    }
}

private fun ImportFilter.label() = when (this) {
    ImportFilter.All -> R.string.import_filter_all
    ImportFilter.ToDecide -> R.string.import_filter_to_decide
    ImportFilter.Owned -> R.string.import_filter_owned
}

@Composable
private fun TrackRow(track: ImportTrack, choice: Choice?, soulseekOn: Boolean, actions: ImportActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.import_see_options)) { actions.onOpen(track.position) }
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
            .testTag(ImportTags.TRACK),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            Text("${track.position + 1}", style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${track.artists.joinToString()} · ${formatDuration(track.durationMs / 1000.0)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track.open && !track.searching && choice == null) {
                Text(stringResource(R.string.import_choose), style = MaterialTheme.typography.labelLarge, color = BvTheme.colors.statusPending)
            }
        }
        val download = track.download
        when {
            download != null -> Text(
                stringResource(download.state.label()),
                style = MaterialTheme.typography.bodySmall,
                color = if (download.state == ImportDownload.State.Failed) BvTheme.colors.statusFailed else BvTheme.colors.statusRunning,
            )
            track.owned -> Text(
                stringResource(R.string.import_owned),
                style = MaterialTheme.typography.bodySmall,
                color = BvTheme.colors.statusAnalyzed,
            )
            else -> Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                val youTube = track.youTube.videoId?.let { Choice.YouTube(track.position, it) }
                Option(
                    source = stringResource(R.string.source_youtube),
                    lines = youTubeLines(track),
                    chosen = choice is Choice.YouTube,
                    onClick = youTube?.let { { actions.onChoose(it) } } ?: { actions.onOpen(track.position) },
                    modifier = Modifier.weight(1f).testTag(ImportTags.YOUTUBE),
                )
                if (soulseekOn) {
                    val soulseek = track.soulseek.option?.let { Choice.Soulseek(track.position, it.id) }
                    Option(
                        source = stringResource(R.string.source_soulseek),
                        lines = soulseekLines(track),
                        chosen = choice is Choice.Soulseek,
                        onClick = soulseek?.let { { actions.onChoose(it) } } ?: { actions.onOpen(track.position) },
                        modifier = Modifier.weight(1f).testTag(ImportTags.SOULSEEK),
                    )
                }
            }
        }
    }
    HorizontalDivider()
}

/** One source for a track: what it has, and how good. Marked when it is the one the plan takes. */
@Composable
private fun Option(source: String, lines: Pair<String, String>, chosen: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = BvTheme.spacing.touchTargetLarge).semantics { selected = chosen },
        shape = MaterialTheme.shapes.small,
        color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            if (chosen) BvTheme.spacing.xs / 2 else BvTheme.spacing.xs / 4,
            if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(Modifier.padding(BvTheme.spacing.s)) {
            Text(
                "$source · ${lines.first}",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (lines.second.isNotEmpty()) {
                Text(lines.second, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun youTubeLines(track: ImportTrack): Pair<String, String> {
    val lane = track.youTube
    return when (lane.state) {
        Lane.Searching -> stringResource(R.string.import_searching) to ""
        Lane.Found -> quality(lane.codec, lane.kbps) to stringResource(R.string.import_same_recording)
        Lane.Failed -> stringResource(R.string.import_not_heard) to ""
        else -> stringResource(R.string.import_not_there) to
            (lane.similarity?.let { stringResource(R.string.import_other_version, percent(it)) } ?: "")
    }
}

@Composable
private fun soulseekLines(track: ImportTrack): Pair<String, String> {
    val lane = track.soulseek
    val option = lane.option
    return when {
        lane.state == Lane.Searching -> stringResource(R.string.import_searching) to ""
        lane.state == Lane.Failed -> stringResource(R.string.import_search_failed) to ""
        option == null -> stringResource(R.string.import_not_there) to stringResource(R.string.import_nobody_shares)
        else -> fileQuality(option) to when {
            !option.sameLength -> stringResource(
                R.string.import_lasts_instead,
                formatDuration(option.durationSecs?.toDouble() ?: 0.0),
                formatDuration(track.durationMs / 1000.0),
            )
            !option.availableNow -> stringResource(R.string.import_would_wait)
            else -> pluralStringResource(R.plurals.import_people, option.sources, option.sources)
        }
    }
}

@Composable
private fun PlanBar(state: ImportUiState, onReview: () -> Unit) {
    Surface(tonalElevation = BvTheme.spacing.xs) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.import_plan_summary, state.fromSoulseek, state.fromYouTube),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val pending = listOfNotNull(
                    state.toDecide.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.import_to_decide, it, it) },
                    state.stillSearching.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.import_still_searching, it, it) },
                ).joinToString(" · ")
                if (pending.isNotEmpty()) {
                    Text(pending, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(
                onClick = onReview,
                enabled = state.plan.isNotEmpty() || state.owned > 0 && state.import?.playlistId == null,
                modifier = Modifier.testTag(ImportTags.REVIEW),
            ) { Text(stringResource(R.string.import_review)) }
        }
    }
}

// ---- one track ------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Detail(track: ImportTrack, state: ImportUiState, actions: ImportActions) {
    var picked by remember(track.position) { mutableStateOf(state.choiceFor(track)) }
    Dialog(onDismissRequest = actions.onCloseDetail, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.import_detail_title)) },
                    navigationIcon = {
                        IconButton(onClick = actions.onCloseDetail) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
                        }
                    },
                )
            },
            bottomBar = {
                if (track.open) {
                    Surface(tonalElevation = BvTheme.spacing.xs) {
                        Button(
                            onClick = {
                                picked?.let(actions.onChoose)
                                actions.onCloseDetail()
                            },
                            enabled = picked != null,
                            modifier = Modifier.fillMaxWidth().padding(BvTheme.spacing.l),
                        ) { Text(stringResource(R.string.import_use_this)) }
                    }
                }
            },
        ) { padding ->
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item {
                    Column(Modifier.padding(BvTheme.spacing.l), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                        Text(track.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(R.string.import_on_spotify, track.artists.joinToString(), formatDuration(track.durationMs / 1000.0)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        track.previewUrl?.let { Preview(it) } ?: Text(
                            stringResource(R.string.import_no_preview),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            stringResource(R.string.import_options_not_playable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val options = state.options
                if (options == null) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l)) }
                } else {
                    item { Group(stringResource(R.string.import_youtube_heard)) }
                    if (options.youTube.isEmpty()) item { Empty(track.youTube.state) }
                    items(options.youTube, key = { "y" + it.id }) { candidate ->
                        val choice = Choice.YouTube(track.position, candidate.id)
                        Candidate(candidate, selected = picked == choice, enabled = track.open) { picked = choice }
                    }
                    if (state.import?.soulseek != null) {
                        item { Group(stringResource(R.string.import_soulseek_files)) }
                        if (options.soulseek.isEmpty()) item { Empty(track.soulseek.state) }
                        items(options.soulseek, key = { "s" + it.id }) { option ->
                            val choice = Choice.Soulseek(track.position, option.id)
                            File(option, track.durationMs, selected = picked == choice, enabled = track.open) { picked = choice }
                        }
                    }
                    if (track.open) {
                        item {
                            TextButton(
                                onClick = {
                                    actions.onSkip(track.position)
                                    actions.onCloseDetail()
                                },
                                modifier = Modifier.padding(horizontal = BvTheme.spacing.s),
                            ) { Text(stringResource(R.string.import_none_fits)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Group(name: String) = Text(
    name.uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = BvTheme.spacing.l, end = BvTheme.spacing.l, top = BvTheme.spacing.l).semantics { heading() },
)

@Composable
private fun Empty(lane: Lane) = Text(
    stringResource(if (lane == Lane.Searching) R.string.import_searching else R.string.import_not_there),
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
)

@Composable
private fun Candidate(candidate: YouTubeCandidate, selected: Boolean, enabled: Boolean, onClick: () -> Unit) = Choosable(
    quality = listOfNotNull(
        quality(candidate.codec, candidate.kbps),
        candidate.secs?.let { formatDuration(it) },
    ).joinToString(" · "),
    what = listOfNotNull(candidate.title, candidate.channel).joinToString(" · "),
    verdict = candidate.similarity.let { similarity ->
        when {
            similarity == null -> stringResource(R.string.import_not_heard)
            candidate.isTheRecording -> stringResource(R.string.import_same_recording_percent, percent(similarity))
            else -> stringResource(R.string.import_other_version_long, percent(similarity))
        }
    },
    good = candidate.isTheRecording,
    selected = selected,
    enabled = enabled,
    onClick = onClick,
)

@Composable
private fun File(option: SoulseekOption, durationMs: Long, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val difference = (option.durationSecs ?: 0) - (durationMs / 1000).toInt()
    Choosable(
        quality = listOfNotNull(fileQuality(option), option.durationSecs?.let { formatDuration(it.toDouble()) }).joinToString(" · "),
        what = option.fileName,
        verdict = listOfNotNull(
            when {
                option.sameLength -> stringResource(R.string.import_same_length)
                difference > 0 -> stringResource(R.string.import_longer, abs(difference))
                else -> stringResource(R.string.import_shorter, abs(difference))
            },
            pluralStringResource(R.plurals.import_people, option.sources, option.sources),
            stringResource(R.string.import_when_connected).takeIf { !option.availableNow },
        ).joinToString(" · "),
        good = option.sameLength && (option.lossless || (option.kbps ?: 0) >= 320),
        selected = selected,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun Choosable(
    quality: String,
    what: String,
    verdict: String,
    good: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(quality, style = MaterialTheme.typography.labelLarge)
            Text(what, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                verdict,
                style = MaterialTheme.typography.bodySmall,
                color = if (good) BvTheme.colors.statusAnalyzed else BvTheme.colors.statusPending,
            )
        }
    }
}

/** Spotify's 30 s of the recording, to compare the options with. */
@Composable
private fun Preview(url: String) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val player = remember(url) {
        ExoPlayer.Builder(context)
            // The library's player stops meanwhile.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .build()
            .apply { setMediaItem(MediaItem.fromUri(url)) }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                loading = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    player.pause()
                    player.seekTo(0)
                }
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.padding(BvTheme.spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
        ) {
            BvPlayPauseButton(playing = playing, loading = loading, onClick = {
                if (player.isPlaying) {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
            })
            Text(stringResource(R.string.import_preview), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---- the plan -------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Review(state: ImportUiState, actions: ImportActions) {
    val import = state.import ?: return
    val byPosition = remember(import) { import.tracks.associateBy { it.position } }
    val lanes = state.plan.filterIsInstance<Choice.Soulseek>().mapNotNull { choice ->
        byPosition[choice.position]?.soulseek?.option?.takeIf { it.id == choice.option }
    }
    val waiting = lanes.count { !it.availableNow }
    Dialog(onDismissRequest = actions.onCloseReview, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.import_review_title)) },
                    navigationIcon = {
                        IconButton(onClick = actions.onCloseReview) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
                        }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = BvTheme.spacing.xs) {
                    Row(
                        Modifier.fillMaxWidth().padding(BvTheme.spacing.l),
                        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
                    ) {
                        OutlinedButton(onClick = actions.onCloseReview, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.import_keep_reviewing))
                        }
                        Button(
                            onClick = actions.onConfirm,
                            enabled = !state.submitting && (import.playlistId != null || state.playlistName.isNotBlank()),
                            modifier = Modifier.weight(1f).testTag(ImportTags.CONFIRM),
                        ) { Text(stringResource(R.string.import_confirm)) }
                    }
                }
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).padding(BvTheme.spacing.l),
                verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
            ) {
                Text(
                    pluralStringResource(R.plurals.import_plan_of, import.tracks.size, import.title, import.tracks.size),
                    style = MaterialTheme.typography.titleMedium,
                )
                val lossless = lanes.count { it.lossless }
                Line(R.string.import_line_soulseek, state.fromSoulseek,
                    stringResource(R.string.import_line_soulseek_detail, lossless, lanes.size - lossless).takeIf { lanes.isNotEmpty() })
                Line(R.string.import_line_youtube, state.fromYouTube, stringResource(R.string.import_line_youtube_detail))
                Line(R.string.import_line_owned, state.owned, stringResource(R.string.import_line_owned_detail))
                Line(R.string.import_line_to_decide, state.toDecide, stringResource(R.string.import_line_to_decide_detail))
                Line(R.string.import_line_searching, state.stillSearching, stringResource(R.string.import_line_searching_detail))
                if (waiting > 0) {
                    Text(
                        pluralStringResource(R.plurals.import_will_wait, waiting, waiting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (import.playlistId == null) {
                    OutlinedTextField(
                        value = state.playlistName,
                        onValueChange = actions.onPlaylistNameChange,
                        label = { Text(stringResource(R.string.import_playlist_name)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Line(what: Int, count: Int, detail: String?) {
    if (count == 0) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(what), style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(BvTheme.spacing.m))
        Text("$count", style = BvTheme.type.numericSmall)
    }
}

// ---- words ----------------------------------------------------------------------

private fun ImportDownload.State.label() = when (this) {
    ImportDownload.State.Queued -> R.string.import_download_queued
    ImportDownload.State.Downloading -> R.string.import_download_running
    ImportDownload.State.Done -> R.string.import_download_done
    ImportDownload.State.Failed -> R.string.import_download_failed
}

/** "Opus 160", "AAC 128". */
private fun quality(codec: String?, kbps: Int?): String {
    val name = when (codec?.substringBefore('.')?.lowercase()) {
        null, "" -> ""
        "mp4a" -> "AAC"
        "opus" -> "Opus"
        else -> codec.substringBefore('.').uppercase()
    }
    return listOfNotNull(name.ifEmpty { null }, kbps?.toString()).joinToString(" ").ifEmpty { "?" }
}

/** "FLAC", "MP3 320". */
private fun fileQuality(option: SoulseekOption): String =
    if (option.lossless) option.format.uppercase() else listOfNotNull(option.format.uppercase(), option.kbps?.toString()).joinToString(" ")

private fun percent(similarity: Double) = (similarity * 100).roundToInt()
