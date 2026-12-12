package com.beatvault.core.youtube

import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.toEntity
import com.beatvault.core.library.toModel
import com.beatvault.core.network.DownloadDto
import com.beatvault.core.network.DownloadRequestDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map

/**
 * YouTube through the server, which is what searches and downloads (design
 * §12.1); this only asks. Downloads live there too, so they go on with the app
 * closed and include the ones started from the CLI.
 */
interface YouTubeRepository {
    suspend fun search(query: String): Outcome<List<Video>>

    /** Title, channel and duration of one video; just its id if they can't be found. */
    suspend fun describe(videoId: String): Outcome<Video>

    /** Ids of the videos the user already downloaded. */
    suspend fun downloadedVideoIds(): Outcome<Set<String>>

    /** The unfinished ones first, then the most recent. */
    suspend fun downloads(): Outcome<List<Download>>

    /** Asking for a [url] that is already downloading only adds it to [playlistIds]. */
    suspend fun download(url: String, title: String?, playlistIds: List<String>): Outcome<Unit>
}

class ServerYouTubeRepository(private val api: SessionApi) : YouTubeRepository {

    override suspend fun search(query: String): Outcome<List<Video>> =
        api.call { searchYouTube(query.trim(), SEARCH_LIMIT) }.map { found ->
            found.filter { it.videoId.isNotEmpty() }
                .distinctBy { it.videoId }
                .map { Video(it.videoId, it.title, it.uploader.takeIf { name -> name != "Unknown" }, it.durationSecs) }
        }

    // YouTube's own search finds a video by its id.
    override suspend fun describe(videoId: String): Outcome<Video> =
        search(videoId).map { found -> found.find { it.id == videoId } ?: Video(videoId) }

    override suspend fun downloadedVideoIds(): Outcome<Set<String>> =
        api.call { completedDownloads() }.map { urls -> urls.mapNotNullTo(HashSet(), ::videoIdOf) }

    override suspend fun downloads(): Outcome<List<Download>> =
        api.call { downloads(DOWNLOADS_LIMIT) }.map { found -> found.map(DownloadDto::toModel) }

    override suspend fun download(url: String, title: String?, playlistIds: List<String>): Outcome<Unit> =
        api.call { startDownload(DownloadRequestDto(url, title, playlistIds)) }.map { }

    private companion object {
        const val SEARCH_LIMIT = 15
        const val DOWNLOADS_LIMIT = 100
    }
}

private fun DownloadDto.toModel(): Download {
    val track = track?.toEntity()?.toModel()
    return Download(
        jobId = jobId,
        url = url,
        videoId = videoIdOf(url),
        title = track?.title ?: title,
        stage = when (status) {
            "pending" -> DownloadStage.Queued
            "running" -> DownloadStage.Downloading
            "succeeded" -> when (track?.status) {
                AnalysisStatus.Pending, AnalysisStatus.Running -> DownloadStage.Analyzing
                AnalysisStatus.Failed -> DownloadStage.AnalysisFailed
                // Null for downloads made before the server kept track of the result.
                AnalysisStatus.Analyzed, null -> DownloadStage.Ready
            }
            else -> DownloadStage.Failed
        },
        error = error,
        track = track,
        playlists = playlists.map { Download.Target(it.id, it.name) },
    )
}
