package com.beatvault.core.library

import com.beatvault.core.network.PlaylistDto
import com.beatvault.core.network.QualityDto
import com.beatvault.core.network.SoundDto
import com.beatvault.core.network.TrackDto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import java.text.Normalizer
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

private val combiningMarks = Regex("\\p{Mn}+")
private val likeWildcards = Regex("""[\\%_]""")

/**
 * Lowercase and without accents, so "cancion" finds "Canción". SQLite's own
 * case-insensitivity only covers ASCII.
 */
internal fun searchKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(combiningMarks, "").lowercase().trim()

/** LIKE pattern matching [query] anywhere in a search key, wildcards taken literally. */
internal fun likePattern(query: String): String =
    "%" + searchKey(query).replace(likeWildcards) { "\\" + it.value } + "%"

internal fun TrackDto.toEntity() = TrackEntity(
    hash = hash,
    title = title?.takeIf { it.isNotBlank() },
    searchKey = searchKey(title.orEmpty()),
    addedAt = epochMillis(addedAt),
    durationSecs = durationSecs,
    bpm = bpm,
    bitrate = bitrate,
    sizeBytes = sizeBytes,
    format = format,
    status = when (analysisStatus) {
        "analyzed" -> AnalysisStatus.Analyzed
        "pending" -> AnalysisStatus.Pending
        "running" -> AnalysisStatus.Running
        "failed" -> AnalysisStatus.Failed
        // A server without the field, or with a state this app doesn't know yet.
        else -> if (bpm != null) AnalysisStatus.Analyzed else AnalysisStatus.Pending
    },
    quality = quality?.takeIf { it !is JsonNull }?.toString(),
)

private val qualityJson = Json { ignoreUnknownKeys = true }

/** A quality the cache can't read (a newer shape, say) is no quality, not a failure. */
internal fun qualityOf(json: String?): SoundQuality? = json?.let {
    try {
        qualityJson.decodeFromString(QualityDto.serializer(), it).toModel()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun QualityDto.toModel() = SoundQuality(
    soundsLike = soundsLike.toModel(),
    claims = claims.toModel(),
    cutoffHz = cutoffHz,
    sampleRate = sampleRate,
    realSampleRate = realSampleRate,
    bits = bits,
    realBits = realBits,
    fakeStereo = fakeStereo,
    clipped = clipped,
    reaches320 = reaches320,
)

private fun SoundDto.toModel(): Sound = when {
    kind == "lossless" -> Sound.Lossless
    kind == "opus" -> Sound.Opus
    kind == "lossy" && kbps != null -> Sound.Lossy(codec ?: "lossy", kbps)
    else -> Sound.Unknown
}

internal fun PlaylistDto.toEntity() = PlaylistEntity(id, name, trackCount, epochMillis(createdAt))

internal fun TrackEntity.toModel() = Track(
    hash = hash,
    title = title,
    addedAt = Instant.ofEpochMilli(addedAt),
    durationSecs = durationSecs,
    bpm = bpm,
    bitrate = bitrate,
    sizeBytes = sizeBytes,
    format = format,
    status = status,
    quality = qualityOf(quality),
)

internal fun PlaylistEntity.toModel() = Playlist(id, name, trackCount)

/** An odd date sorts last instead of failing the whole sync. */
internal fun epochMillis(rfc3339: String): Long = try {
    OffsetDateTime.parse(rfc3339).toInstant().toEpochMilli()
} catch (_: DateTimeParseException) {
    0
}
