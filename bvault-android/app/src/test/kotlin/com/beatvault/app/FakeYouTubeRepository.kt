package com.beatvault.app

import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.DownloadSummary
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.YouTubePlaylist
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.spotifyTrackUrl
import com.beatvault.core.youtube.watchUrl
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred

fun download(videoId: String, stage: DownloadStage, vararg playlists: String) = Download(
    jobId = videoId.hashCode().toLong(),
    source = DownloadSource.YouTube,
    videoId = videoId,
    title = "Video $videoId",
    stage = stage,
    date = Instant.parse("2026-12-13T10:00:00Z"),
    playlists = playlists.map { Download.Target(it, it) },
)

class FakeYouTubeRepository : YouTubeRepository {
    data class Request(val url: String, val title: String?, val playlistIds: List<String>)

    var found = emptyList<Video>()
    var downloadedBefore = emptySet<String>()
    val requests = mutableListOf<Request>()
    var list: Outcome<VideoList> = Outcome.Failure(AppError.NotFound)
    var mine: Outcome<List<YouTubePlaylist>> = Outcome.Failure(AppError.YouTubeSignIn)

    /** What the server says of a batch; by default, that all of it is on its way. */
    var summary: DownloadSummary? = null

    /** Makes every call fail while set. */
    var failure: Outcome.Failure? = null

    /** When set, searches wait for it. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun search(query: String): Outcome<List<Video>> {
        gate?.await()
        return failure ?: Outcome.Success(found)
    }

    override suspend fun describe(videoId: String): Outcome<Video> {
        gate?.await()
        return failure ?: Outcome.Success(found.find { it.id == videoId } ?: Video(videoId))
    }

    override suspend fun downloadedVideoIds() = failure ?: Outcome.Success(downloadedBefore)

    override suspend fun playlist(url: String): Outcome<VideoList> {
        gate?.await()
        return failure ?: list
    }

    var spotify: Outcome<VideoList> = Outcome.Failure(AppError.NotFound)
    val spotifyAsked = mutableListOf<String>()

    override suspend fun spotifyPlaylist(url: String): Outcome<VideoList> {
        spotifyAsked += url
        return failure ?: spotify
    }

    override suspend fun myPlaylists() = failure ?: mine

    override suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary> {
        failure?.let { return it }
        requests += videos.map { Request(if (it.spotify != null) spotifyTrackUrl(it.id) else watchUrl(it.id), it.title, playlistIds) }
        return Outcome.Success(summary ?: DownloadSummary(videos.size))
    }
}
