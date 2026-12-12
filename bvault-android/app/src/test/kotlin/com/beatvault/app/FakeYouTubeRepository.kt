package com.beatvault.app

import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.Download
import com.beatvault.core.youtube.DownloadStage
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.YouTubeRepository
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
    var looks = 0

    /** Makes every call fail while set. */
    var failure: Outcome.Failure? = null

    /** Makes only the download of this URL fail. */
    var refused: Pair<String, Outcome.Failure>? = null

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

    override suspend fun download(url: String, title: String?, playlistIds: List<String>): Outcome<Unit> {
        refused?.let { (refusedUrl, why) -> if (url == refusedUrl) return why }
        failure?.let { return it }
        requests += Request(url, title, playlistIds)
        return Outcome.Success(Unit)
    }
}
