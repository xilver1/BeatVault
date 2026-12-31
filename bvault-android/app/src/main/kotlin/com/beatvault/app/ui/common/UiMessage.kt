package com.beatvault.app.ui.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.core.network.AppError
import com.beatvault.core.youtube.DownloadSummary

/** Outcome of something the user did, shown once as a snackbar. */
sealed interface UiMessage {
    data class AddedToPlaylist(val count: Int, val playlist: String) : UiMessage
    data class RemovedFromPlaylist(val count: Int) : UiMessage
    data class DownloadsStarted(val summary: DownloadSummary) : UiMessage
    data class SignedOut(val device: String?) : UiMessage
    data object YouTubeConnected : UiMessage
    data object YouTubeSessionLent : UiMessage
    data object NotYouTubeCookies : UiMessage
    data object NoBrowser : UiMessage
    data class Failed(val error: AppError) : UiMessage
    data object PlaylistNameTaken : UiMessage
    data class FilesSaving(val count: Int, val folder: String) : UiMessage
    data object NoRoomToShare : UiMessage
}

@Composable
private fun UiMessage.text(): String = when (this) {
    is UiMessage.AddedToPlaylist -> pluralStringResource(R.plurals.message_added, count, count, playlist)
    is UiMessage.RemovedFromPlaylist -> pluralStringResource(R.plurals.message_removed, count, count)
    is UiMessage.DownloadsStarted -> summary.text()
    is UiMessage.SignedOut -> stringResource(R.string.message_signed_out, device ?: stringResource(R.string.device_unnamed))
    UiMessage.YouTubeConnected -> stringResource(R.string.message_youtube_connected)
    UiMessage.YouTubeSessionLent -> stringResource(R.string.message_youtube_lent)
    UiMessage.NoBrowser -> stringResource(R.string.message_no_browser)
    UiMessage.NotYouTubeCookies -> stringResource(R.string.message_not_youtube_cookies)
    is UiMessage.Failed -> error.message()
    UiMessage.PlaylistNameTaken -> stringResource(R.string.playlist_name_taken)
    is UiMessage.FilesSaving -> pluralStringResource(R.plurals.message_files_saving, count, count, folder)
    UiMessage.NoRoomToShare -> stringResource(R.string.message_no_room_to_share)
}

@Composable
private fun DownloadSummary.text(): String = listOfNotNull(
    started.takeIf { it > 0 || reused + notFiled == 0 }?.let { pluralStringResource(R.plurals.message_downloads_started, it, it) },
    reused.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.message_downloads_reused, it, it) },
    notFiled.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.message_downloads_not_filed, it, it) },
).joinToString(". ")

/** With [onOpenDownloads], the message that some have started leads to them. */
@Composable
fun UiMessageEffect(message: UiMessage?, snackbar: SnackbarHostState, onShown: () -> Unit, onOpenDownloads: (() -> Unit)? = null) {
    if (message == null) return
    val text = message.text()
    val action = if (message is UiMessage.DownloadsStarted && onOpenDownloads != null) stringResource(R.string.action_see) else null
    LaunchedEffect(message) {
        try {
            // By default, one with an action would stay until dismissed.
            val result = snackbar.showSnackbar(text, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onOpenDownloads?.invoke()
        } finally {
            onShown()
        }
    }
}
