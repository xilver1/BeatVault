package com.beatvault.core.server

import java.net.URI
import java.net.URISyntaxException

/**
 * Base URL of a BeatVault server, normalised: `https://host[:port]`, lowercase
 * host, no trailing slash, no path, query or fragment.
 *
 * HTTPS only: the app never talks to the server in clear text (technical design
 * §4). A bare host such as `192.168.0.200.nip.io` is accepted and gets `https://`.
 */
@JvmInline
value class ServerUrl private constructor(val value: String) {

    /** Absolute URL for an API path such as `/auth/login`. */
    fun resolve(path: String): String = value + if (path.startsWith("/")) path else "/$path"

    override fun toString(): String = value

    sealed interface ParseError {
        data object Empty : ParseError
        data object Malformed : ParseError
        data object NotHttps : ParseError
        data object MissingHost : ParseError
        data object HasPath : ParseError
        data object HasQueryOrFragment : ParseError
        data object HasCredentials : ParseError
    }

    sealed interface Result {
        data class Ok(val url: ServerUrl) : Result
        data class Invalid(val error: ParseError) : Result
    }

    companion object {
        /** The home-lab ingress, reachable on the LAN and over Tailscale. */
        const val DEFAULT = "https://192.168.0.200.nip.io"

        fun parse(input: String): Result {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return Result.Invalid(ParseError.Empty)

            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            if (withScheme.substringAfter("://").isEmpty()) return Result.Invalid(ParseError.MissingHost)
            val uri = try {
                URI(withScheme)
            } catch (_: URISyntaxException) {
                return Result.Invalid(ParseError.Malformed)
            }

            if (!uri.scheme.equals("https", ignoreCase = true)) {
                return Result.Invalid(ParseError.NotHttps)
            }
            if (uri.rawUserInfo != null) return Result.Invalid(ParseError.HasCredentials)
            val host = uri.host ?: return Result.Invalid(
                if (uri.rawAuthority.isNullOrEmpty()) ParseError.MissingHost else ParseError.Malformed,
            )
            if (uri.rawQuery != null || uri.rawFragment != null) {
                return Result.Invalid(ParseError.HasQueryOrFragment)
            }
            val path = uri.rawPath.orEmpty()
            if (path.isNotEmpty() && path != "/") return Result.Invalid(ParseError.HasPath)

            val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
            return Result.Ok(ServerUrl("https://${host.lowercase()}$port"))
        }

        /** For values that were validated before being persisted. */
        fun fromTrusted(value: String): ServerUrl =
            (parse(value) as? Result.Ok)?.url ?: error("invalid stored server URL: $value")
    }
}
