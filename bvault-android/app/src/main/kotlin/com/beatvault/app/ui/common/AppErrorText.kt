package com.beatvault.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.core.network.AppError

/** The single place where errors become user-facing Spanish text (design §13.3). */
@Composable
fun AppError.message(): String = when (this) {
    AppError.Network -> stringResource(R.string.error_network)
    AppError.Tls -> stringResource(R.string.error_tls)
    AppError.Unauthorized -> stringResource(R.string.error_unauthorized)
    AppError.NotFound -> stringResource(R.string.error_not_found)
    AppError.YouTubeSignIn -> stringResource(R.string.error_youtube_sign_in)
    AppError.SoundCloudSignIn -> stringResource(R.string.error_soundcloud_sign_in)
    AppError.GoogleDenied -> stringResource(R.string.error_google_denied)
    is AppError.GoogleUnreachable -> stringResource(R.string.error_google_unreachable, reason)
    is AppError.Google -> stringResource(R.string.error_google, listOf(code.toString(), detail).filter { it.isNotEmpty() }.joinToString(": "))
    AppError.GoogleUnavailable -> stringResource(R.string.error_google_unavailable)
    AppError.NotSetUp -> stringResource(R.string.error_not_set_up)
    AppError.Protocol -> stringResource(R.string.error_protocol)
    is AppError.BadRequest -> message
    is AppError.Conflict -> message
    is AppError.Server -> stringResource(R.string.error_server, code)
}
