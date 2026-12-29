package com.beatvault.core.downloads

import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.epochMillis
import com.beatvault.core.library.toEntity
import com.beatvault.core.library.toModel
import com.beatvault.core.network.DownloadDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map
import com.beatvault.core.youtube.spotifyIdOf
import com.beatvault.core.youtube.videoIdOf
import java.time.Instant

/**
 * What the server is bringing to the library, from any source. It does the work, so
 * downloads go on with the app closed and include the ones started from the CLI.
 */
interface Downloads {
    /** The unfinished ones first, then the most recent, up to [limit]. */
    suspend fun recent(limit: Int = RECENT): Outcome<List<Download>>

    /** Asks again for a failed one, for the same playlists. */
    suspend fun retry(jobId: Long): Outcome<Unit>

    /** Stops one that hasn't started, such as a [DownloadStage.Waiting] one. */
    suspend fun cancel(jobId: Long): Outcome<Unit>

    companion object {
        const val RECENT = 100

        /** In practice, every download there has been. */
        const val ALL = 5_000
    }
}

class ServerDownloads(private val api: SessionApi) : Downloads {
    override suspend fun recent(limit: Int): Outcome<List<Download>> =
        api.call { downloads(limit) }.map { found -> found.map(DownloadDto::toModel) }

    override suspend fun retry(jobId: Long): Outcome<Unit> = api.call { retryDownload(jobId) }.map { }

    override suspend fun cancel(jobId: Long): Outcome<Unit> = api.call { cancelDownload(jobId) }
}

private fun DownloadDto.toModel(): Download {
    val track = track?.toEntity()?.toModel()
    return Download(
        jobId = jobId,
        source = when (source) {
            "soulseek" -> DownloadSource.Soulseek
            "soundcloud" -> DownloadSource.SoundCloud
            else -> DownloadSource.YouTube
        },
        videoId = url?.let { videoIdOf(it) ?: spotifyIdOf(it) },
        title = track?.title ?: title,
        stage = when (status) {
            "pending" -> if (waitingUntil != null) DownloadStage.Waiting else DownloadStage.Queued
            "running" -> DownloadStage.Downloading
            "succeeded" -> when (track?.status) {
                AnalysisStatus.Pending, AnalysisStatus.Running -> DownloadStage.Analyzing
                AnalysisStatus.Failed -> DownloadStage.AnalysisFailed
                // Null for downloads made before the server kept track of the result.
                AnalysisStatus.Analyzed, null -> DownloadStage.Ready
            }
            else -> DownloadStage.Failed
        },
        date = Instant.ofEpochMilli(epochMillis(finishedAt ?: createdAt)),
        error = error,
        track = track,
        playlists = playlists.map { Download.Target(it.id, it.name) },
        waitingUntil = waitingUntil?.let { Instant.ofEpochMilli(epochMillis(it)) },
        attempts = attempts,
        chosenIn = import?.let { Download.ImportRef(it.id, it.position) },
        url = url,
    )
}
