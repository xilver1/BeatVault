package com.beatvault.core.network

import com.beatvault.engine.export.Manifest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Wire models of the export-builder. No defaults in what is sent: they would be left out.

@Serializable
data class CreateExportDto(
    val playlists: List<ExportPlaylistDto>,
    @SerialName("track_ids") val trackIds: Map<String, Int>,
    val background: Boolean,
    /** Ids of the tracks another program put on the stick, which playlists name `kept:<id>`. */
    val keep: List<Int>,
    /** The stick's `export.pdb`, base64, when there is something to [keep]. */
    @SerialName("stick_pdb") val stickPdb: String?,
)

@Serializable
data class ExportPlaylistDto(val name: String, val hashes: List<String>)

@Serializable
data class ExportAcceptedDto(@SerialName("export_id") val id: String)

@Serializable
data class ExportStatusDto(
    /** `building`, `failed` or `ready`. */
    val state: String,
    // While building.
    val done: Int = 0,
    val total: Int = 0,
    // Once ready.
    val manifest: Manifest? = null,
    @SerialName("track_ids") val trackIds: Map<String, Int> = emptyMap(),
    val skipped: List<SkippedTrackDto> = emptyList(),
)

/** [reason] is `not_in_library` or `not_analyzed`. */
@Serializable
data class SkippedTrackDto(val hash: String, val reason: String)

@Serializable
data class InspectionDto(val tracks: List<InspectedTrackDto>, val playlists: List<InspectedPlaylistDto>)

@Serializable
data class InspectedTrackDto(
    val id: Int,
    val path: String,
    val title: String = "",
    /** Only for tracks of the user's own library. */
    val hash: String? = null,
    val artist: String = "",
    @SerialName("analyze_path") val analyzePath: String = "",
    val artwork: String = "",
)

@Serializable
data class InspectedPlaylistDto(val name: String, @SerialName("track_ids") val trackIds: List<Int>)
