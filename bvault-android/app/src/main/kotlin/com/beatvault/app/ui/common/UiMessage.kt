package com.beatvault.app.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.core.network.AppError

/** Outcome of something the user did, shown once as a snackbar. */
sealed interface UiMessage {
    data class AddedToPlaylist(val count: Int, val playlist: String) : UiMessage
    data class RemovedFromPlaylist(val count: Int) : UiMessage
    data class DownloadsStarted(val count: Int) : UiMessage
    data class Failed(val error: AppError) : UiMessage
    data object PlaylistNameTaken : UiMessage
}

@Composable
private fun UiMessage.text(): String = when (this) {
    is UiMessage.AddedToPlaylist -> pluralStringResource(R.plurals.message_added, count, count, playlist)
    is UiMessage.RemovedFromPlaylist -> pluralStringResource(R.plurals.message_removed, count, count)
    is UiMessage.DownloadsStarted -> pluralStringResource(R.plurals.message_downloads_started, count, count)
    is UiMessage.Failed -> error.message()
    UiMessage.PlaylistNameTaken -> stringResource(R.string.playlist_name_taken)
}

@Composable
fun UiMessageEffect(message: UiMessage?, snackbar: SnackbarHostState, onShown: () -> Unit) {
    if (message == null) return
    val text = message.text()
    LaunchedEffect(message) {
        try {
            snackbar.showSnackbar(text)
        } finally {
            onShown()
        }
    }
}
