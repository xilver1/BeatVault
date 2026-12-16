package com.beatvault.core.youtube

import com.beatvault.core.google.GoogleYouTube
import com.beatvault.core.network.BatchRequestDto
import com.beatvault.core.network.BatchVideoDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SearchResultDto
import com.beatvault.core.network.SpotifyTrackDto
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map

/**
 * YouTube through the server, which is what searches and downloads (design
 * §12.1); this only asks. The playlists of the user come from Google (§12.2).
 */
interface YouTubeRepository {
    suspend fun search(query: String): Outcome<List<Video>>

    /** Title, channel and duration of one video; just its id if they can't be found. */
    suspend fun describe(videoId: String): Outcome<Video>

    /** The videos of the playlist at [url], as the user sees it. */
    suspend fun playlist(url: String): Outcome<VideoList>

    /** The tracks of a public Spotify playlist, in order, to be found on YouTube as they download. */
    suspend fun spotifyPlaylist(url: String): Outcome<VideoList>

    /** Fails with [com.beatvault.core.network.AppError.YouTubeSignIn] unless the user lets us read them. */
    suspend fun myPlaylists(): Outcome<List<YouTubePlaylist>>

    /** Ids of the videos the user already downloaded. */
    suspend fun downloadedVideoIds(): Outcome<Set<String>>

    /** Asks for all the [videos] at once. Those already in the library only join [playlistIds]. */
    suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary>
}

class ServerYouTubeRepository(private val api: SessionApi, private val google: GoogleYouTube) : YouTubeRepository {

    override suspend fun search(query: String): Outcome<List<Video>> =
        api.call { searchYouTube(query.trim(), SEARCH_LIMIT) }.map { it.toVideos() }

    // YouTube's own search finds a video by its id.
    override suspend fun describe(videoId: String): Outcome<Video> =
        search(videoId).map { found -> found.find { it.id == videoId } ?: Video(videoId) }

    // Google shows the private ones too; the server, also the mixes YouTube makes
    // up, and it needs no permission.
    override suspend fun playlist(url: String): Outcome<VideoList> {
        val own = playlistIdOf(url)?.let { google.playlist(it) }
        if (own is Outcome.Success) return own
        return api.call { youTubePlaylist(url) }.map { VideoList(it.title, it.entries.toVideos()) }
    }

    override suspend fun spotifyPlaylist(url: String): Outcome<VideoList> =
        api.call { spotifyPlaylist(url) }.map { list ->
            VideoList(list.title, list.tracks.mapNotNull { it.toVideo() })
        }

    override suspend fun myPlaylists(): Outcome<List<YouTubePlaylist>> = google.myPlaylists()

    override suspend fun downloadedVideoIds(): Outcome<Set<String>> =
        api.call { completedDownloads() }.map { urls -> urls.mapNotNullTo(HashSet()) { videoIdOf(it) ?: spotifyIdOf(it) } }

    override suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary> =
        api.call { startDownloads(BatchRequestDto(videos.map(::toRequest), playlistIds)) }
            .map { DownloadSummary(it.queued, it.reused, it.unknown) }

    private companion object {
        const val SEARCH_LIMIT = 15
    }
}

/** One video for the server to download, or one Spotify track for it to find first. */
internal fun toRequest(video: Video): BatchVideoDto = when (val track = video.spotify) {
    null -> BatchVideoDto(watchUrl(video.id), video.title)
    else -> BatchVideoDto(
        url = spotifyTrackUrl(video.id),
        title = video.title,
        match = SpotifyTrackDto(track.title, track.artists, track.durationMs, track.previewUrl),
    )
}

private fun SpotifyTrackDto.toVideo(): Video? = id?.let { id ->
    Video(
        id = spotifyVideoId(id),
        title = title,
        channel = artists.joinToString(", ").ifEmpty { null },
        durationSecs = durationMs / 1000.0,
        spotify = SpotifyTrack(title, artists, durationMs, previewUrl),
    )
}

private fun List<SearchResultDto>.toVideos(): List<Video> =
    filter { it.videoId.isNotEmpty() }
        .distinctBy { it.videoId }
        .map { Video(it.videoId, it.title, it.uploader.takeIf { name -> name != "Unknown" }, it.durationSecs) }
