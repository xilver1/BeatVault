package com.beatvault.core.youtube

import com.beatvault.core.google.GoogleYouTube
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.toEntity
import com.beatvault.core.library.toModel
import com.beatvault.core.network.BatchRequestDto
import com.beatvault.core.network.BatchVideoDto
import com.beatvault.core.network.DownloadDto
import com.beatvault.core.network.DownloadRequestDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SearchResultDto
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map

/**
 * YouTube through the server, which is what searches and downloads (design
 * §12.1); this only asks. The playlists of the user come from Google (§12.2). Downloads live there too, so they go on with the app
 * closed and include the ones started from the CLI.
 */
interface YouTubeRepository {
    suspend fun search(query: String): Outcome<List<Video>>

    /** Title, channel and duration of one video; just its id if they can't be found. */
    suspend fun describe(videoId: String): Outcome<Video>

    /** The videos of the playlist at [url], as the user sees it. */
    suspend fun playlist(url: String): Outcome<VideoList>

    /** Fails with [com.beatvault.core.network.AppError.YouTubeSignIn] unless the user lets us read them. */
    suspend fun myPlaylists(): Outcome<List<YouTubePlaylist>>

    /** Ids of the videos the user already downloaded. */
    suspend fun downloadedVideoIds(): Outcome<Set<String>>

    /** The unfinished ones first, then the most recent. */
    suspend fun downloads(): Outcome<List<Download>>

    /** Asks for all the [videos] at once. Those already in the library only join [playlistIds]. */
    suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary>

    /** Asks again for a [url] as it was first requested: not all come from YouTube. */
    suspend fun retry(url: String, title: String?, playlistIds: List<String>): Outcome<Unit>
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

    override suspend fun myPlaylists(): Outcome<List<YouTubePlaylist>> = google.myPlaylists()

    override suspend fun downloadedVideoIds(): Outcome<Set<String>> =
        api.call { completedDownloads() }.map { urls -> urls.mapNotNullTo(HashSet(), ::videoIdOf) }

    override suspend fun downloads(): Outcome<List<Download>> =
        api.call { downloads(DOWNLOADS_LIMIT) }.map { found -> found.map(DownloadDto::toModel) }

    override suspend fun download(videos: List<Video>, playlistIds: List<String>): Outcome<DownloadSummary> =
        api.call { startDownloads(BatchRequestDto(videos.map { BatchVideoDto(watchUrl(it.id), it.title) }, playlistIds)) }
            .map { DownloadSummary(it.queued, it.reused, it.unknown) }

    override suspend fun retry(url: String, title: String?, playlistIds: List<String>): Outcome<Unit> =
        api.call { startDownload(DownloadRequestDto(url, title, playlistIds)) }.map { }

    private companion object {
        const val SEARCH_LIMIT = 15
        const val DOWNLOADS_LIMIT = 100
    }
}

private fun List<SearchResultDto>.toVideos(): List<Video> =
    filter { it.videoId.isNotEmpty() }
        .distinctBy { it.videoId }
        .map { Video(it.videoId, it.title, it.uploader.takeIf { name -> name != "Unknown" }, it.durationSecs) }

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
