package com.beatvault.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Wire models, mirroring bvault-app/api/openapi.yaml. Field names match the API
// (snake_case) through @SerialName; Kotlin names stay idiomatic.

@Serializable
data class CredentialsDto(
    val username: String,
    val password: String,
    /** Proposed field (M3); servers that don't know it ignore it. */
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
)

@Serializable
data class PlaylistDto(
    val id: String,
    val name: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("track_count") val trackCount: Int = 0,
)

/** One value per column, 0 to 127. */
@Serializable
data class WaveformDto(val height: List<Int>, val low: List<Int>, val mid: List<Int>, val high: List<Int>)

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

@Serializable
data class DownloadRequestDto(
    val url: String,
    val title: String?,
    @SerialName("playlist_ids") val playlistIds: List<String>,
)

@Serializable
data class DownloadAcceptedDto(@SerialName("job_id") val jobId: Long)

@Serializable
data class DownloadDto(
    @SerialName("job_id") val jobId: Long,
    val url: String,
    val title: String? = null,
    /** `pending`, `running`, `succeeded`, `failed` or `dead`. */
    val status: String,
    val error: String? = null,
    val track: TrackDto? = null,
    val playlists: List<PlaylistRefDto> = emptyList(),
)

@Serializable
data class PlaylistRefDto(val id: String, val name: String)
