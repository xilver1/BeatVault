package com.beatvault.core.google

import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.YouTubePlaylist
import com.beatvault.core.youtube.playlistUrl
import okhttp3.OkHttpClient
import java.time.Duration
import java.time.format.DateTimeParseException

/** Reads playlists as the user, private ones included. Only reads: the server downloads. */
class GoogleYouTube(
    private val account: BrowserGoogleAccount,
    http: OkHttpClient,
    endpoints: GoogleEndpoints = GoogleEndpoints(),
) {
    private val api: YouTubeDataApi = googleApi(endpoints.youTube, http)

    suspend fun myPlaylists(): Outcome<List<YouTubePlaylist>> {
        val found = account.withToken { auth ->
            allPages { api.myPlaylists(auth, it) }
                .map { YouTubePlaylist(it.snippet.title, playlistUrl(it.id), it.contentDetails.itemCount) }
        }
        // What Google says of an account that never used YouTube.
        return if (((found as? Outcome.Failure)?.error as? AppError.Google)?.code == 404) Outcome.Success(emptyList()) else found
    }

    /** Fails with [AppError.NotFound] if the user can't see it, or YouTube makes it up for each visitor. */
    suspend fun playlist(id: String): Outcome<VideoList> = when (
        val found = account.withToken { auth ->
            api.playlist(auth, id).items.firstOrNull()?.let { playlist ->
                val ids = allPages { api.items(auth, id, it) }.map { it.contentDetails.videoId }.distinct()
                val videos = ids.chunked(PAGE).flatMap { api.videos(auth, it.joinToString(",")).items }.associateBy { it.id }
                VideoList(playlist.snippet.title, ids.mapNotNull { videos[it]?.toModel() })
            }
        }
    ) {
        is Outcome.Failure -> found
        is Outcome.Success -> found.value?.let { Outcome.Success(it) } ?: Outcome.Failure(AppError.NotFound)
    }

    private suspend fun <T> allPages(get: suspend (String?) -> PageDto<T>): List<T> {
        val all = mutableListOf<T>()
        var next: String? = null
        do {
            val page = get(next)
            all += page.items
            next = page.nextPageToken
        } while (next != null && all.size < MAX_ITEMS)
        return all.take(MAX_ITEMS)
    }

    private fun VideoDto.toModel() = Video(id, snippet.title, snippet.channelTitle, seconds(contentDetails.duration))

    private fun seconds(duration: String?): Double? = try {
        duration?.let { Duration.parse(it).seconds.toDouble() }?.takeIf { it > 0 }
    } catch (_: DateTimeParseException) {
        null
    }

    private companion object {
        const val PAGE = 50

        /** As many as the server takes at once. */
        const val MAX_ITEMS = 1000
    }
}
