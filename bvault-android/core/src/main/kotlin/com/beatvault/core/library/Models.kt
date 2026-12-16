package com.beatvault.core.library

import java.time.Instant

enum class AnalysisStatus { Analyzed, Pending, Running, Failed }

/** A kind of sound, as anyone who buys music knows them. */
sealed interface Sound {
    /** As good as a CD, or better: FLAC, WAV, AIFF. */
    data object Lossless : Sound

    /** A lossy [codec] (`mp3`, `aac`) at the usual MP3 rate nearest its [kbps]. */
    data class Lossy(val codec: String, val kbps: Int) : Sound

    /** Through Opus, then converted: worse than a 320. Its bitrate can't be told. */
    data object Opus : Sound

    /** Too short or too quiet to tell. */
    data object Unknown : Sound
}

/**
 * What a track's sound is really worth, judged by the sound alone, and what its file
 * says. A 320 kbps MP3 made from a 128 sounds like the 128: its treble stops at 17 kHz.
 */
data class SoundQuality(
    /** Never better than [claims]. */
    val soundsLike: Sound,
    val claims: Sound,
    /** Where the treble stops short, if it does. */
    val cutoffHz: Int? = null,
    val sampleRate: Int = 44_100,
    /** 44.1 or 48 kHz, when the file's rate is higher and nothing is above that one's limit. */
    val realSampleRate: Int? = null,
    /** Bits per sample of a lossless file. */
    val bits: Int? = null,
    /** The bits used, when fewer than [bits]: 16 padded to 24. */
    val realBits: Int? = null,
    /** Both channels the same: mono passed off as stereo. */
    val fakeStereo: Boolean = false,
    /** Moments held flat at full scale. The master's: every copy has them. */
    val clipped: Int = 0,
    /** At least as good as a 320 kbps MP3; null when there is no telling. */
    val reaches320: Boolean? = null,
)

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
    /** Null until analyzed, and for analyses made before it was measured. */
    val quality: SoundQuality? = null,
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
