package com.beatvault.core.imports

import com.beatvault.core.library.epochMillis
import com.beatvault.core.network.ChoiceDto
import com.beatvault.core.network.ImportTrackDto
import com.beatvault.core.network.ImportViewDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.PlanDto
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.SoulseekOptionDto
import com.beatvault.core.network.StartImportDto
import com.beatvault.core.network.map
import java.time.Instant

/**
 * A Spotify playlist brought in track by track (milestone M18). The server looks
 * for each track on YouTube and on Soulseek at once and suggests where to get it
 * from; nothing is downloaded until the user confirms a [plan].
 */
interface SpotifyImports {
    /** Reads the playlist at [url] and starts looking for its tracks. Returns its id. */
    suspend fun start(url: String): Outcome<String>

    suspend fun get(id: String): Outcome<SpotifyImport>

    /** The user's latest imports, newest first. */
    suspend fun recent(): Outcome<List<ImportSummary>>

    /** Everything found for the track at [position]. */
    suspend fun options(id: String, position: Int): Outcome<TrackOptions>

    /**
     * Downloads each chosen track from its source into a playlist, named [playlistName]
     * the first time, where they keep Spotify's order. Tracks already here join it too.
     */
    suspend fun plan(id: String, playlistName: String?, choices: Collection<Choice>): Outcome<PlanResult>
}

data class ImportSummary(val id: String, val title: String, val tracks: Int, val createdAt: Instant)

data class SpotifyImport(
    val id: String,
    val title: String,
    /** Null until a plan is confirmed. */
    val playlistId: String?,
    val youTube: Progress,
    /** Null when the server has no Soulseek. */
    val soulseek: Progress?,
    val tracks: List<ImportTrack>,
)

/** Of one source's search: [good] are the verified on YouTube and the lossless or 320 on Soulseek. */
data class Progress(val done: Int, val good: Int, val of: Int) {
    val finished get() = done >= of
}

data class ImportTrack(
    val position: Int,
    val spotifyId: String,
    val title: String,
    val artists: List<String>,
    val durationMs: Long,
    val previewUrl: String?,
    /** In the library already, from an earlier download of this track. */
    val owned: Boolean,
    val youTube: YouTubeLane,
    val soulseek: SoulseekLane,
    /** By the rule; null when it is the user's to decide. */
    val suggested: Source?,
    /** What a confirmed plan took, and how that download goes. */
    val chosen: Choice?,
    val download: ImportDownload?,
) {
    /** What the plan takes unless the user says otherwise. */
    val byDefault: Choice?
        get() = when (suggested) {
            Source.Soulseek -> soulseek.option?.let { Choice.Soulseek(position, it.id) }
            Source.YouTube -> youTube.videoId?.let { Choice.YouTube(position, it) }
            null -> null
        }

    val searching get() = youTube.state == Lane.Searching || soulseek.state == Lane.Searching

    /** Still to be put in a plan. */
    val open get() = download == null && !owned
}

enum class Source { YouTube, Soulseek }

enum class Lane {
    Searching,

    /** YouTube: the recording, heard. Soulseek: lossless or 320, of the same length. */
    Found,

    /** Soulseek only: there, but worse or of another length. */
    Weak,
    NotFound,
    Failed,

    /** The server has no Soulseek. */
    Off,
    ;

    companion object {
        fun of(wire: String) = when (wire) {
            "found" -> Found
            "weak" -> Weak
            "not_found" -> NotFound
            "failed" -> Failed
            "off" -> Off
            else -> Searching
        }
    }
}

data class YouTubeLane(
    val state: Lane,
    val videoId: String? = null,
    val codec: String? = null,
    val kbps: Int? = null,
    /** Of the video found or, if none was the recording, of the closest one. */
    val similarity: Double? = null,
)

data class SoulseekLane(val state: Lane, val option: SoulseekOption? = null)

data class SoulseekOption(
    val id: Int,
    val fileName: String,
    val format: String,
    val kbps: Int?,
    val durationSecs: Int?,
    val sizeBytes: Long,
    val sources: Int,
    /** Someone has a free slot: it would start at once. */
    val availableNow: Boolean,
    /** As long as on Spotify, give or take 2 s. */
    val sameLength: Boolean,
    val lossless: Boolean,
)

data class YouTubeCandidate(
    val id: String,
    val title: String?,
    val channel: String?,
    val secs: Double?,
    val similarity: Double?,
    val codec: String?,
    val kbps: Int?,
    /** Why it couldn't be heard. */
    val error: String?,
) {
    val isTheRecording get() = (similarity ?: 0.0) >= SAME_RECORDING
}

/** As yt-dlp-ingest decides it. */
const val SAME_RECORDING = 0.95

data class TrackOptions(val youTube: List<YouTubeCandidate>, val soulseek: List<SoulseekOption>)

sealed interface Choice {
    val position: Int

    data class YouTube(override val position: Int, val videoId: String) : Choice
    data class Soulseek(override val position: Int, val option: Int) : Choice
}

data class ImportDownload(val jobId: Long, val state: State, val error: String?) {
    enum class State { Queued, Downloading, Done, Failed }
}

data class PlanResult(val queued: Int, val filed: Int, val playlistId: String)

class ServerSpotifyImports(private val api: SessionApi) : SpotifyImports {
    override suspend fun start(url: String): Outcome<String> = api.call { startImport(StartImportDto(url)) }.map { it.id }

    override suspend fun get(id: String): Outcome<SpotifyImport> = api.call { import(id) }.map(ImportViewDto::toModel)

    override suspend fun recent(): Outcome<List<ImportSummary>> = api.call { imports() }.map { found ->
        found.map { ImportSummary(it.id, it.title, it.tracks, Instant.ofEpochMilli(epochMillis(it.createdAt))) }
    }

    override suspend fun options(id: String, position: Int): Outcome<TrackOptions> =
        api.call { importOptions(id, position) }.map { found ->
            TrackOptions(
                youTube = found.youtube.map {
                    YouTubeCandidate(it.id, it.title, it.channel, it.secs, it.similarity, it.codec, it.kbps, it.error)
                },
                soulseek = found.soulseek.map(SoulseekOptionDto::toModel),
            )
        }

    override suspend fun plan(id: String, playlistName: String?, choices: Collection<Choice>): Outcome<PlanResult> =
        api.call { importPlan(id, PlanDto(playlistName, choices.map(Choice::toDto))) }
            .map { PlanResult(it.queued, it.filed, it.playlistId) }
}

private fun ImportViewDto.toModel() = SpotifyImport(
    id = id,
    title = title,
    playlistId = playlistId,
    youTube = Progress(youtube.done, youtube.good, youtube.of),
    soulseek = soulseek?.let { Progress(it.done, it.good, it.of) },
    tracks = tracks.map(ImportTrackDto::toModel),
)

private fun ImportTrackDto.toModel() = ImportTrack(
    position = position,
    spotifyId = spotifyId,
    title = title,
    artists = artists,
    durationMs = durationMs,
    previewUrl = previewUrl,
    owned = owned,
    youTube = YouTubeLane(Lane.of(youtube.state), youtube.videoId, youtube.codec, youtube.kbps, youtube.similarity),
    soulseek = SoulseekLane(Lane.of(soulseek.state), soulseek.option?.toModel()),
    suggested = sourceOf(suggested),
    chosen = choice?.let {
        when (sourceOf(it.source)) {
            Source.YouTube -> it.videoId?.let { video -> Choice.YouTube(position, video) }
            Source.Soulseek -> it.option?.let { option -> Choice.Soulseek(position, option) }
            null -> null
        }
    },
    download = download?.let {
        val state = when (it.status) {
            "pending" -> ImportDownload.State.Queued
            "running" -> ImportDownload.State.Downloading
            "succeeded" -> ImportDownload.State.Done
            else -> ImportDownload.State.Failed
        }
        ImportDownload(it.jobId, state, it.error)
    },
)

private fun sourceOf(wire: String?) = when (wire) {
    "youtube" -> Source.YouTube
    "soulseek" -> Source.Soulseek
    else -> null
}

private fun SoulseekOptionDto.toModel() =
    SoulseekOption(id, fileName, format, kbps, durationSecs, sizeBytes, sources, availableNow, sameLength, lossless)

private fun Choice.toDto() = when (this) {
    is Choice.YouTube -> ChoiceDto("youtube", position, videoId = videoId)
    is Choice.Soulseek -> ChoiceDto("soulseek", position, option = option)
}
