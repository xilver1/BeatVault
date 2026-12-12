package com.beatvault.app.ui.youtube

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.components.BvPlaylistCard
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
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var signingIn by rememberSaveable { mutableStateOf(false) }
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
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    if (signingIn) {
        YouTubeSignIn(
            onCookies = { header -> viewModel.onBrowserCookies(header).also { if (it) signingIn = false } },
            onClose = { signingIn = false },
        )
        return
    }
    YouTubeScreen(
        state = state,
        actions = remember(viewModel, onBack) {
            YouTubeActions(
                onBack = onBack,
                onRetry = viewModel::load,
                onSignIn = { signingIn = true },
                onImport = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) },
                onDisconnect = viewModel::onDisconnect,
                onOpenPlaylist = viewModel::onOpenPlaylist,
            )
        },
        snackbar = snackbar,
        bottomBar = bottomBar,
    )
}

/** What the YouTube screen can ask for. */
class YouTubeActions(
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onSignIn: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onOpenPlaylist: (YouTubePlaylist) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeScreen(
    state: YouTubeUiState,
    actions: YouTubeActions,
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
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                YouTubeUiState.Loading -> BvLoading()
                is YouTubeUiState.Failed -> BvErrorState(state.error, actions.onRetry)
                is YouTubeUiState.Disconnected -> Connect(state.expired, actions)
                is YouTubeUiState.Connected -> LazyColumn {
                    items(state.playlists, key = { it.url }) { playlist ->
                        BvPlaylistCard(
                            name = playlist.title,
                            detail = playlist.videoCount?.let { pluralStringResource(R.plurals.video_count, it, it) },
                            icon = R.drawable.ic_queue_music,
                            onClick = { actions.onOpenPlaylist(playlist) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Connect(expired: Boolean, actions: YouTubeActions) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BvTheme.spacing.xl),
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
        Button(onClick = actions.onSignIn, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.youtube_connect)) }
        TextButton(onClick = actions.onImport, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.youtube_import)) }
    }
}

@Preview
@Composable
private fun DisconnectedPreview() {
    BvTheme { YouTubeScreen(YouTubeUiState.Disconnected(expired = true), YouTubeActions()) }
}

@Preview
@Composable
private fun ConnectedPreview() {
    val playlists = listOf(YouTubePlaylist("Techno 2026", "a", 48), YouTubePlaylist("Vídeos que me gustan", "b", null))
    BvTheme { YouTubeScreen(YouTubeUiState.Connected(playlists), YouTubeActions()) }
}
