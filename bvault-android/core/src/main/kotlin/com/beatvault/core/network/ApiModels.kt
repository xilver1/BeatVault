package com.beatvault.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Wire models, mirroring bvault-app/api/openapi.yaml. Field names match the API
// (snake_case) through @SerialName; Kotlin names stay idiomatic.

@Serializable
data class CredentialsDto(
    val username: String,
    val password: String,
    /** What the user will recognise this phone by in their list of devices. */
    @SerialName("device_name") val deviceName: String? = null,
)

@Serializable
data class SessionDto(
    val token: String,
    @SerialName("user_id") val userId: String,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
data class TrackDto(
    val hash: String,
    val title: String? = null,
    @SerialName("added_at") val addedAt: String,
    @SerialName("duration_secs") val durationSecs: Double? = null,
    val bpm: Double? = null,
    val bitrate: Int? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
    val format: String? = null,
    /** `analyzed`, `pending`, `running` or `failed`. A string so a new state can't break parsing. */
    @SerialName("analysis_status") val analysisStatus: String? = null,
    /** A [QualityDto], read only when shown: a shape this app doesn't know can't break the sync. */
    val quality: JsonElement? = null,
)

@Serializable
data class SoundDto(
    /** `lossless`, `lossy`, `opus` or `unknown`. A string so a new kind can't break parsing. */
    val kind: String,
    val codec: String? = null,
    val kbps: Int? = null,
)

@Serializable
data class QualityDto(
    @SerialName("sounds_like") val soundsLike: SoundDto,
    val claims: SoundDto,
    @SerialName("cutoff_hz") val cutoffHz: Int? = null,
    @SerialName("sample_rate") val sampleRate: Int = 44_100,
    @SerialName("real_sample_rate") val realSampleRate: Int? = null,
    val bits: Int? = null,
    @SerialName("real_bits") val realBits: Int? = null,
    @SerialName("fake_stereo") val fakeStereo: Boolean = false,
    val clipped: Int = 0,
    @SerialName("reaches_320") val reaches320: Boolean? = null,
)

@Serializable
data class LookupDto(val hashes: List<String>)

@Serializable
data class PlaylistDto(
    val id: String,
    val name: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("track_count") val trackCount: Int = 0,
)

@Serializable
data class GridDto(val bpm: Double, @SerialName("downbeat_ms") val downbeatMs: Double)

@Serializable
data class CueDto(
    val slot: Int,
    @SerialName("time_ms") val timeMs: Double,
    val color: Int = 0,
    val name: String = "",
)

/** A track's hot cues and beat grid, and the analysis' own grid. */
@Serializable
data class MarksDto(
    val version: Int,
    val grid: GridDto? = null,
    val cues: List<CueDto> = emptyList(),
    val analyzed: GridDto? = null,
    @SerialName("player_lag_ms") val playerLagMs: Double = 0.0,
)

/** New marks, and the version they were made on. */
@Serializable
data class MarksChangeDto(val version: Int, val grid: GridDto?, val cues: List<CueDto>)

@Serializable
data class MarksSavedDto(val version: Int)

/** Creates a playlist, or adds [hashes] to the one that already has this [name]. */
@Serializable
data class CreatePlaylistDto(val name: String, val hashes: List<String>)

@Serializable
data class CreatedIdDto(val id: String)

@Serializable
data class RenamePlaylistDto(val name: String)

@Serializable
data class RemoveTracksDto(val hashes: List<String>)

@Serializable
data class SearchResultDto(
    val title: String,
    val uploader: String,
    @SerialName("video_id") val videoId: String,
    @SerialName("duration_secs") val durationSecs: Double? = null,
)

/** A whole YouTube playlist at once. */
@Serializable
data class BatchRequestDto(val videos: List<BatchVideoDto>, @SerialName("playlist_ids") val playlistIds: List<String>)

@Serializable
data class BatchVideoDto(val url: String, val title: String?, val match: SpotifyTrackDto? = null)

/** A track of a Spotify playlist; [id] is Spotify's, absent where it is what to look for. */
@Serializable
data class SpotifyTrackDto(
    val title: String,
    val artists: List<String>,
    @SerialName("duration_ms") val durationMs: Long,
    @SerialName("preview_url") val previewUrl: String? = null,
    val id: String? = null,
)

@Serializable
data class SpotifyPlaylistDto(val title: String, val tracks: List<SpotifyTrackDto>)

@Serializable
data class BatchResultDto(val queued: Int, val reused: Int, val unknown: Int)

@Serializable
data class YouTubePlaylistDto(val title: String, val entries: List<SearchResultDto>)

@Serializable
data class YouTubeCookiesDto(@SerialName("cookies_txt") val cookiesTxt: String)

/** `ok`, `expired` or `missing`. */
@Serializable
data class YouTubeStatusDto(val status: String)

@Serializable
data class DeviceDto(
    val id: String,
    @SerialName("device_name") val deviceName: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String,
    val current: Boolean,
)

@Serializable
data class DownloadAcceptedDto(@SerialName("job_id") val jobId: Long)

@Serializable
data class DownloadDto(
    @SerialName("job_id") val jobId: Long,
    /** `youtube` or `soulseek`. */
    val source: String,
    /** Only from YouTube. */
    val url: String? = null,
    val title: String? = null,
    /** `pending`, `running`, `succeeded`, `failed` or `dead`. */
    val status: String,
    val error: String? = null,
    val track: TrackDto? = null,
    val playlists: List<PlaylistRefDto> = emptyList(),
    @SerialName("created_at") val createdAt: String,
    /** Null until it ends, well or badly. */
    @SerialName("finished_at") val finishedAt: String? = null,
    /** A Soulseek file nobody has sent yet: when it is asked for again. */
    @SerialName("waiting_until") val waitingUntil: String? = null,
    val attempts: Int = 0,
    /** The Spotify import it was chosen in. */
    val import: ImportRefDto? = null,
)

@Serializable
data class ImportRefDto(val id: String, val position: Int)

// ---- Spotify imports (M18)

@Serializable
data class StartImportDto(val url: String)

@Serializable
data class ImportIdDto(val id: String)

@Serializable
data class ImportSummaryDto(val id: String, val title: String, val tracks: Int, @SerialName("created_at") val createdAt: String)

@Serializable
data class ImportProgressDto(val done: Int, val good: Int, val of: Int)

@Serializable
data class ImportViewDto(
    val id: String,
    val title: String,
    @SerialName("playlist_id") val playlistId: String? = null,
    val youtube: ImportProgressDto,
    val soulseek: ImportProgressDto? = null,
    val tracks: List<ImportTrackDto>,
)

@Serializable
data class ImportTrackDto(
    val position: Int,
    @SerialName("spotify_id") val spotifyId: String,
    val title: String,
    val artists: List<String>,
    @SerialName("duration_ms") val durationMs: Long,
    @SerialName("preview_url") val previewUrl: String? = null,
    val owned: Boolean = false,
    val youtube: YouTubeLaneDto,
    val soulseek: SoulseekLaneDto,
    /** `youtube`, `soulseek` or absent. */
    val suggested: String? = null,
    val choice: ChoiceDto? = null,
    val download: ImportDownloadDto? = null,
)

@Serializable
data class YouTubeLaneDto(
    val state: String,
    @SerialName("video_id") val videoId: String? = null,
    val codec: String? = null,
    val kbps: Int? = null,
    val similarity: Double? = null,
)

@Serializable
data class SoulseekLaneDto(val state: String, val option: SoulseekOptionDto? = null)

@Serializable
data class SoulseekOptionDto(
    val id: Int,
    @SerialName("file_name") val fileName: String,
    val format: String,
    val kbps: Int? = null,
    @SerialName("duration_secs") val durationSecs: Int? = null,
    @SerialName("size_bytes") val sizeBytes: Long,
    val sources: Int,
    @SerialName("available_now") val availableNow: Boolean,
    @SerialName("same_length") val sameLength: Boolean,
    val lossless: Boolean,
)

@Serializable
data class ImportDownloadDto(@SerialName("job_id") val jobId: Long, val status: String, val error: String? = null)

/** One track's source; `video_id` for YouTube, `option` for Soulseek. */
@Serializable
data class ChoiceDto(
    val source: String,
    val position: Int? = null,
    @SerialName("video_id") val videoId: String? = null,
    val option: Int? = null,
)

@Serializable
data class TrackOptionsDto(val youtube: List<YouTubeCandidateDto>, val soulseek: List<SoulseekOptionDto>)

@Serializable
data class YouTubeCandidateDto(
    val id: String,
    val title: String? = null,
    val channel: String? = null,
    val secs: Double? = null,
    val where: String? = null,
    val similarity: Double? = null,
    val codec: String? = null,
    val kbps: Int? = null,
    val error: String? = null,
)

@Serializable
data class PlanDto(@SerialName("playlist_name") val playlistName: String? = null, val choices: List<ChoiceDto>)

@Serializable
data class PlanAcceptedDto(val queued: Int, val filed: Int, @SerialName("playlist_id") val playlistId: String)

@Serializable
data class PlaylistRefDto(val id: String, val name: String)

@Serializable
data class UploadedDto(val hash: String)

/** [mode] is `ai` or `words`. */
@Serializable
data class SoulseekRequestDto(val prompt: String, val mode: String)

@Serializable
data class SearchIdDto(val id: Long)

@Serializable
data class SoulseekSummaryDto(
    val id: Long,
    val prompt: String,
    /** As in [DownloadDto]. */
    val status: String,
    @SerialName("track_count") val trackCount: Int,
)

@Serializable
data class SoulseekSearchDto(
    val id: Long,
    val prompt: String,
    val mode: String,
    val status: String,
    val error: String? = null,
    val steps: List<SoulseekStepDto> = emptyList(),
    val reply: String? = null,
    val tracks: List<SoulseekTrackDto> = emptyList(),
)

@Serializable
data class SoulseekStepDto(val query: String, val files: Int? = null)

@Serializable
data class SoulseekTrackDto(
    val id: Int,
    val title: String,
    val artist: String? = null,
    val version: String? = null,
    val note: String? = null,
    /** `high`, `medium` or `low`. */
    val confidence: String? = null,
    @SerialName("meets_request") val meetsRequest: Boolean,
    val format: String,
    val kbps: Int? = null,
    @SerialName("duration_secs") val durationSecs: Double? = null,
    @SerialName("size_bytes") val sizeBytes: Long,
    val sources: Int,
    @SerialName("available_now") val availableNow: Boolean,
    /** Status of its latest download, if any. */
    val download: String? = null,
)

@Serializable
data class SoulseekDownloadDto(
    @SerialName("track_ids") val trackIds: List<Int>,
    @SerialName("playlist_ids") val playlistIds: List<String>,
)

@Serializable
data class SoulseekQueuedDto(val queued: Int)

// ---- SoundCloud (M25) ----

@Serializable
data class SoundCloudStatusDto(val status: String)

@Serializable
data class SoundCloudSessionDto(val token: String)

@Serializable
data class SoundCloudTrackDto(
    val url: String,
    val title: String,
    val artist: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Double? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    /** `original`, `aac_160`, `low`, `drm`, `preview` or `blocked`. */
    val quality: String,
    @SerialName("external_download") val externalDownload: String? = null,
)

@Serializable
data class SoundCloudTracksDto(val tracks: List<SoundCloudTrackDto>, val next: String? = null)

@Serializable
data class SoundCloudPlaylistSummaryDto(
    val title: String,
    val url: String,
    /** `own`, `liked` or `for_you`. */
    val kind: String,
    @SerialName("track_count") val trackCount: Int? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
)

@Serializable
data class SoundCloudPlaylistDto(val title: String, val url: String, val tracks: List<SoundCloudTrackDto>)
