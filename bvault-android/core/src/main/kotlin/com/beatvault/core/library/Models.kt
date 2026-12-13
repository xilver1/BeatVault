package com.beatvault.core.library

import java.time.Instant

enum class AnalysisStatus { Analyzed, Pending, Running, Failed }

/** A track in the user's library. [durationSecs], [bpm] and [bitrate] are null until analyzed. */
data class Track(
    val hash: String,
    val title: String?,
    val addedAt: Instant,
    val durationSecs: Double?,
    val bpm: Double?,
    val bitrate: Int?,
    val sizeBytes: Long?,
    val format: String?,
    val status: AnalysisStatus,
)

data class Playlist(
    val id: String,
    val name: String,
    val trackCount: Int,
)

enum class TrackSort { Newest, Title, Bpm }

data class TrackFilter(
    val query: String = "",
    val onlyUnanalyzed: Boolean = false,
    /** Only those added in the last [RECENT_DAYS] days. */
    val onlyRecent: Boolean = false,
    val sort: TrackSort = TrackSort.Newest,
) {
    companion object {
        const val RECENT_DAYS = 7L
    }
}
