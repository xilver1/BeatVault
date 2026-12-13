package com.beatvault.app.ui.youtube

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.youtube.YouTubePlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A cookies.txt with every site a browser knows is still far below this. */
private const val MAX_FILE_CHARS = 2_000_000

@Composable
fun YouTubeRoute(onBack: () -> Unit, bottomBar: @Composable () -> Unit, viewModel: YouTubeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lent by viewModel.lent.collectAsStateWithLifecycle()
    val page by viewModel.page.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
                        val text = StringBuilder()
                        lines.takeWhile { text.length < MAX_FILE_CHARS }.forEach { text.appendLine(it) }
                        text.toString()
                    }
                }.getOrNull()
            }
            viewModel.onCookiesFile(text)
        }
    }
    LaunchedEffect(page) { page?.let { viewModel.onPageOpened(context.openInBrowser(it)) } }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    BackHandler(enabled = state == YouTubeUiState.Asking, onBack = viewModel::load)
    YouTubeScreen(
        state = state,
        actions = remember(viewModel, onBack) {
            YouTubeActions(
                onBack = onBack,
                onRetry = viewModel::load,
                onConnect = viewModel::onConnect,
                onOpenPageAgain = viewModel::onOpenPageAgain,
                onDisconnect = viewModel::onDisconnect,
                onOpenPlaylist = viewModel::onOpenPlaylist,
                onOpenLink = viewModel::onOpenLink,
                onImport = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) },
                onTakeBack = viewModel::onTakeBack,
            )
        },
        lent = lent,
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

/** A real browser, over the app: Google refuses to be shown inside one. */
private fun Context.openInBrowser(url: String): Boolean = try {
    CustomTabsIntent.Builder()
        .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
        .build()
        .launchUrl(this, url.toUri())
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** What the YouTube screen can ask for. */
class YouTubeActions(
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onConnect: () -> Unit = {},
    val onOpenPageAgain: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onOpenPlaylist: (YouTubePlaylist) -> Unit = {},
    /** Says whether it was a YouTube link. */
    val onOpenLink: (String) -> Boolean = { true },
    val onImport: () -> Unit = {},
    val onTakeBack: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeScreen(
    state: YouTubeUiState,
    actions: YouTubeActions,
    /** The server holds a session of the user's. */
    lent: Boolean = false,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.youtube_mine)) },
                navigationIcon = { BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), actions.onBack) },
                actions = {
                    if (state is YouTubeUiState.Connected) {
                        TextButton(onClick = actions.onDisconnect) { Text(stringResource(R.string.youtube_disconnect)) }
                    }
                },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { BvFloating() },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                YouTubeUiState.Loading -> BvLoading()
                YouTubeUiState.Asking -> Asking(actions)
                is YouTubeUiState.Failed -> {
                    LinkField(actions.onOpenLink)
                    BvErrorState(state.error, actions.onRetry)
                }
                is YouTubeUiState.Disconnected -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Connect(state.expired, actions)
                    LinkField(actions.onOpenLink)
                    Lend(lent, actions)
                }
                is YouTubeUiState.Connected -> LazyColumn(contentPadding = belowFloating()) {
                    item { LinkField(actions.onOpenLink) }
                    if (state.playlists.isEmpty()) {
                        item { Explanation(stringResource(R.string.youtube_none), stringResource(R.string.youtube_none_body)) }
                    }
                    items(state.playlists, key = { it.url }) { playlist ->
                        BvPlaylistCard(
                            name = playlist.title,
                            detail = playlist.videoCount?.let { pluralStringResource(R.plurals.video_count, it, it) },
                            icon = R.drawable.ic_queue_music,
                            onClick = { actions.onOpenPlaylist(playlist) },
                        )
                    }
                    item { Lend(lent, actions) }
                }
            }
        }
    }
}

@Composable
private fun Connect(expired: Boolean, actions: YouTubeActions) {
    Column(
        modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.m),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
    ) {
        Text(
            stringResource(if (expired) R.string.youtube_expired else R.string.youtube_missing),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(R.string.youtube_why), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.youtube_privacy),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = actions.onConnect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.youtube_connect)) }
    }
}

/** What is left here while the browser is in front, or if the user comes back without answering. */
@Composable
private fun Asking(actions: YouTubeActions) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BvTheme.spacing.l),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
    ) {
        Text(stringResource(R.string.youtube_asking), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.youtube_asking_body), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = actions.onOpenPageAgain, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.youtube_asking_again)) }
        TextButton(onClick = actions.onRetry, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
    }
}

/** For the playlists of other people, which need no account. */
@Composable
private fun LinkField(onOpen: (String) -> Boolean) {
    var link by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    val open = { wrong = link.isNotBlank() && !onOpen(link) }
    OutlinedTextField(
        value = link,
        onValueChange = {
            link = it
            wrong = false
        },
        label = { Text(stringResource(R.string.youtube_link)) },
        supportingText = { Text(stringResource(if (wrong) R.string.youtube_link_wrong else R.string.youtube_link_hint)) },
        trailingIcon = { TextButton(onClick = open, enabled = link.isNotBlank()) { Text(stringResource(R.string.youtube_link_open)) } },
        isError = wrong,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { open() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
    )
}

/** Rarely needed, so it comes last. */
@Composable
private fun Lend(lent: Boolean, actions: YouTubeActions) {
    Column {
        Explanation(stringResource(R.string.youtube_blocked), stringResource(if (lent) R.string.youtube_lent else R.string.youtube_blocked_body))
        TextButton(
            onClick = if (lent) actions.onTakeBack else actions.onImport,
            modifier = Modifier.padding(horizontal = BvTheme.spacing.s),
        ) { Text(stringResource(if (lent) R.string.youtube_take_back else R.string.youtube_import)) }
    }
}

@Composable
private fun Explanation(title: String, body: String) {
    Column(
        modifier = Modifier.padding(start = BvTheme.spacing.l, end = BvTheme.spacing.l, top = BvTheme.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Preview
@Composable
private fun DisconnectedPreview() {
    BvTheme { YouTubeScreen(YouTubeUiState.Disconnected(expired = true), YouTubeActions()) }
}

@Preview
@Composable
private fun AskingPreview() {
    BvTheme { YouTubeScreen(YouTubeUiState.Asking, YouTubeActions()) }
}

@Preview
@Composable
private fun ConnectedPreview() {
    val playlists = listOf(YouTubePlaylist("Techno 2026", "a", 48), YouTubePlaylist("Vídeos que me gustan", "b", null))
    BvTheme { YouTubeScreen(YouTubeUiState.Connected(playlists), YouTubeActions(), lent = true) }
}
