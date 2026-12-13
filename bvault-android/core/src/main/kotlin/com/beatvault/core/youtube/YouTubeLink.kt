package com.beatvault.core.youtube

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What a YouTube link points at. */
sealed interface YouTubeLink {
    data class Video(val id: String) : YouTubeLink

    /** A whole playlist, with no particular video. */
    data class Playlist(val url: String) : YouTubeLink
}

private val videoId = Regex("[A-Za-z0-9_-]{11}")
private val whitespace = Regex("\\s+")
private val youTubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
private val videoPaths = setOf("shorts", "live", "embed", "v")

/** The first YouTube link in [text], which may be what another app shared: a title, then a link. */
fun findYouTubeLink(text: String): YouTubeLink? = text.split(whitespace).firstNotNullOfOrNull(::parseLink)

private fun parseLink(word: String): YouTubeLink? {
    val url = (if ("://" in word) word else "https://$word").toHttpUrlOrNull() ?: return null
    val id = when (url.host) {
        "youtu.be" -> url.pathSegments.first()
        in youTubeHosts -> url.queryParameter("v") ?: url.pathSegments.getOrNull(1).takeIf { url.pathSegments[0] in videoPaths }
        else -> return null
    }
    return when {
        id != null && videoId.matches(id) -> YouTubeLink.Video(id)
        url.isPlaylist() -> YouTubeLink.Playlist(url.toString())
        else -> null
    }
}

/** The id in [url] if it names a playlist, even next to one of its videos. */
internal fun playlistIdOf(url: String): String? =
    url.toHttpUrlOrNull()?.takeIf { it.host in youTubeHosts || it.host == "youtu.be" }?.queryParameter("list")?.takeIf(String::isNotEmpty)

fun playlistUrl(id: String): String = "https://www.youtube.com/playlist?list=$id"

/**
 * What to open for [text] where a playlist is expected: the whole of it, also if
 * the link was copied while playing one of its videos. Null if there is no YouTube link.
 */
fun findPlaylist(text: String): String? = text.split(whitespace).firstNotNullOfOrNull { word ->
    playlistIdOf(if ("://" in word) word else "https://$word")?.let(::playlistUrl)
} ?: (findYouTubeLink(text) as? YouTubeLink.Video)?.let { watchUrl(it.id) }

private fun HttpUrl.isPlaylist() = queryParameter("list") != null

/** [text] without its links: what is left to search for when none of them is from YouTube. */
fun withoutLinks(text: String): String =
    text.split(whitespace).filterNot { "://" in it }.joinToString(" ").trim()

/**
 * The one form videos are requested in, the same the CLI uses for playlists. The
 * server recognises repeated downloads by URL, so every client has to agree; and
 * a link copied from a playlist would otherwise download all of it.
 */
fun watchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

/** The video a past download was for. Those made with the CLI may be a bare id. */
internal fun videoIdOf(downloadedUrl: String): String? =
    (findYouTubeLink(downloadedUrl) as? YouTubeLink.Video)?.id ?: downloadedUrl.takeIf(videoId::matches)
