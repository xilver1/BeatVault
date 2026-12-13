package com.beatvault.core.soulseek

import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.SoulseekDownloadDto
import com.beatvault.core.network.SoulseekRequestDto
import com.beatvault.core.network.SoulseekSearchDto
import com.beatvault.core.network.SoulseekTrackDto
import com.beatvault.core.network.map

/** How what the user writes is understood. */
enum class SearchMode(internal val wire: String) {
    /** A model works out what to search for, and which of what comes up is it. */
    Described("ai"),

    /** Files with all those words in their path. */
    Words("words"),
}

/** One of the searches made for what the user asked. [files] is null until it ends. */
data class SearchStep(val query: String, val files: Int?)

/** How likely a track is to be what was asked for. */
enum class Confidence { High, Medium, Low }

data class FoundTrack(
    /** Only within its search. */
    val id: Int,
    val title: String,
    val artist: String? = null,
    val version: String? = null,
    val note: String? = null,
    val confidence: Confidence? = null,
    /** It has the quality and format asked for. */
    val meetsRequest: Boolean = true,
    val format: String,
    val kbps: Int? = null,
    val durationSecs: Double? = null,
    val sizeBytes: Long,
    /** Users that have it. */
    val sources: Int = 1,
    /** One of them can send it right away. */
    val availableNow: Boolean = true,
    /** How its latest download is going. Null if it was never asked for. */
    val download: DownloadStage? = null,
) {
    val name: String
        get() = listOfNotNull(artist, title).joinToString(" - ") + version?.let { " ($it)" }.orEmpty()

    val canBeChosen get() = download == null || download == DownloadStage.Failed
}

/** The reasons a search fails that the user can understand or act on. */
enum class SearchProblem {
    SoulseekOffline,

    /** The model's budget is spent. Searching by words still works. */
    BudgetSpent,

    /** The model doesn't answer. Searching by words still works. */
    ModelUnavailable,
    Other,
    ;

    companion object {
        fun of(error: String?): SearchProblem = when (error?.substringBefore(':')) {
            "soulseek_offline" -> SoulseekOffline
            "ai_budget" -> BudgetSpent
            "ai_unavailable" -> ModelUnavailable
            else -> Other
        }
    }
}

data class SoulseekSearch(
    val id: Long,
    val prompt: String,
    val mode: SearchMode,
    /** Still looking. */
    val running: Boolean,
    val problem: SearchProblem? = null,
    val steps: List<SearchStep> = emptyList(),
    /** What the model says about what it found. */
    val reply: String? = null,
    /** The most likely first. */
    val tracks: List<FoundTrack> = emptyList(),
)

data class RecentSearch(val id: Long, val prompt: String, val running: Boolean, val failed: Boolean, val trackCount: Int)

/**
 * Soulseek through the server, which has the account and keeps looking with the app
 * closed. Fails with [com.beatvault.core.network.AppError.NotSetUp] if it has none.
 */
interface Soulseek {
    /** Starts looking, and returns the id to follow it by. */
    suspend fun start(prompt: String, mode: SearchMode): Outcome<Long>
    suspend fun search(id: Long): Outcome<SoulseekSearch>
    suspend fun recent(): Outcome<List<RecentSearch>>

    /** Returns how many are being downloaded. */
    suspend fun download(searchId: Long, trackIds: Collection<Int>, playlistIds: List<String>): Outcome<Int>
}

class ServerSoulseek(private val api: SessionApi) : Soulseek {
    override suspend fun start(prompt: String, mode: SearchMode): Outcome<Long> =
        api.call { startSoulseekSearch(SoulseekRequestDto(prompt.trim(), mode.wire)) }.map { it.id }

    override suspend fun search(id: Long): Outcome<SoulseekSearch> =
        api.call { soulseekSearch(id) }.map(SoulseekSearchDto::toModel)

    override suspend fun recent(): Outcome<List<RecentSearch>> = api.call { soulseekSearches() }.map { found ->
        found.map { RecentSearch(it.id, it.prompt, isRunning(it.status), hasFailed(it.status), it.trackCount) }
    }

    override suspend fun download(searchId: Long, trackIds: Collection<Int>, playlistIds: List<String>): Outcome<Int> =
        api.call { downloadFromSoulseek(searchId, SoulseekDownloadDto(trackIds.toList(), playlistIds)) }.map { it.queued }
}

private fun isRunning(status: String) = status == "pending" || status == "running"

private fun hasFailed(status: String) = !isRunning(status) && status != "succeeded"

private fun SoulseekSearchDto.toModel() = SoulseekSearch(
    id = id,
    prompt = prompt,
    mode = if (mode == SearchMode.Words.wire) SearchMode.Words else SearchMode.Described,
    running = isRunning(status),
    problem = if (hasFailed(status)) SearchProblem.of(error) else null,
    steps = steps.map { SearchStep(it.query, it.files) },
    reply = reply,
    tracks = tracks.map(SoulseekTrackDto::toModel),
)

private fun SoulseekTrackDto.toModel() = FoundTrack(
    id = id,
    title = title,
    artist = artist,
    version = version,
    note = note,
    confidence = when (confidence) {
        "high" -> Confidence.High
        "medium" -> Confidence.Medium
        "low" -> Confidence.Low
        else -> null
    },
    meetsRequest = meetsRequest,
    format = format,
    kbps = kbps,
    durationSecs = durationSecs,
    sizeBytes = sizeBytes,
    sources = sources,
    availableNow = availableNow,
    download = when (download) {
        null -> null
        "pending" -> DownloadStage.Queued
        "running" -> DownloadStage.Downloading
        "succeeded" -> DownloadStage.Ready
        else -> DownloadStage.Failed
    },
)
