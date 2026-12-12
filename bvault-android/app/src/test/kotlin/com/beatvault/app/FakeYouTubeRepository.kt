package com.beatvault.app

import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.Download
import com.beatvault.core.youtube.DownloadStage
import com.beatvault.core.youtube.DownloadSummary
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.YouTubePlaylist
import com.beatvault.core.youtube.YouTubeRepository
import com.beatvault.core.youtube.watchUrl
import kotlinx.coroutines.CompletableDeferred

fun download(videoId: String, stage: DownloadStage, vararg playlists: String) = Download(
    jobId = videoId.hashCode().toLong(),
    url = "https://www.youtube.com/watch?v=$videoId",
    videoId = videoId,
    title = "Video $videoId",
    stage = stage,
    playlists = playlists.map { Download.Target(it, it) },
)

class FakeYouTubeRepository : YouTubeRepository {
    data class Request(val url: String, val title: String?, val playlistIds: List<String>)

    var found = emptyList<Video>()
    var downloadedBefore = emptySet<String>()
    var downloads = emptyList<Download>()
    val requests = mutableListOf<Request>()
    var list: Outcome<VideoList> = Outcome.Failure(AppError.NotFound)
    var mine: Outcome<List<YouTubePlaylist>> = Outcome.Failure(AppError.YouTubeSignIn)

    /** What the server says of a batch; by default, that all of it is on its way. */
    var summary: DownloadSummary? = null
    var looks = 0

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

    override suspend fun downloads(): Outcome<List<Download>> {
        looks++
        return failure ?: Outcome.Success(downloads)
    }

    override suspend fun playlist(url: String): Outcome<VideoList> {
        gate?.await()
        return failure ?: list
    }

    override suspend fun myPlaylists() = failure ?: mine

    override suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary> {
        failure?.let { return it }
        requests += videos.map { Request(watchUrl(it.id), it.title, playlistIds) }
        return Outcome.Success(summary ?: DownloadSummary(videos.size))
    }

    override suspend fun retry(url: String, title: String?, playlistIds: List<String>): Outcome<Unit> {
        failure?.let { return it }
        requests += Request(url, title, playlistIds)
        return Outcome.Success(Unit)
    }
}
