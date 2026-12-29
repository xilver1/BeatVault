package com.beatvault.core.network

/**
 * Every failure the UI can show, independent of the transport. Messages for the
 * user are mapped from these in the app module (one place, in Spanish).
 */
sealed interface AppError {
    /** No route to the server: offline, Tailscale down, DNS, timeout. */
    data object Network : AppError

    /** TLS failed — typically a certificate not issued by the BeatVault CA. */
    data object Tls : AppError

    /** Missing, invalid or expired session; also wrong credentials on login. */
    data object Unauthorized : AppError

    data object NotFound : AppError

    data class Conflict(val message: String) : AppError

    /** YouTube doesn't recognise the user: not connected, or no longer. */
    data object YouTubeSignIn : AppError

    /** The server holds no SoundCloud session of the user's, or SoundCloud refused it. */
    data object SoundCloudSignIn : AppError

    /** The user closed Google's page, or didn't allow reading their playlists. */
    data object GoogleDenied : AppError

    /** The phone got no answer from Google. [reason] is the technical one, to be told apart. */
    data class GoogleUnreachable(val reason: String) : AppError

    /** Google answered, but not what was asked. [detail] in its own words. */
    data class Google(val code: Int, val detail: String) : AppError

    /** This build doesn't carry what Google knows the app by. */
    data object GoogleUnavailable : AppError

    /** The server runs without this source of music. */
    data object NotSetUp : AppError

    data class BadRequest(val message: String) : AppError

    /** Any other non-2xx answer. `message` is the server's `{"error"}` text, if any. */
    data class Server(val code: Int, val message: String?) : AppError

    /** The server answered something this client cannot parse (version skew). */
    data object Protocol : AppError
}

sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Success -> Outcome.Success(transform(value))
    is Outcome.Failure -> this
}
