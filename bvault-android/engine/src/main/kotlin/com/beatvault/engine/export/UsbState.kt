package com.beatvault.engine.export

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** `BVAULT/state.json`: the source of truth for BeatVault content on a stick (design §10.3). */
@Serializable
data class UsbState(
    val format: Int = FORMAT,
    val server: String,
    @SerialName("user_id") val userId: String,
    @SerialName("exported_at") val exportedAt: String,
    @SerialName("app_version") val appVersion: String,
    val tracks: Map<String, UsbTrack> = emptyMap(),
    val playlists: List<UsbPlaylist> = emptyList(),
    val files: Map<String, FileRecord> = emptyMap(),
    /** Tracks another program put on the stick, kept as they are. Playlists name them [KeptTrack.member]. */
    val kept: List<KeptTrack> = emptyList(),
) {
    companion object {
        /** 2: [kept]. An app that knows only 1 would drop those tracks, so it must not write here. */
        const val FORMAT = 2
    }
}

/**
 * A track another program (rekordbox) put on the stick. BeatVault never copies,
 * rewrites nor deletes its files, and writes its row in `export.pdb` again as it
 * was (design §10.3.2).
 */
@Serializable
data class KeptTrack(
    /** Its id on the stick, which it keeps. */
    val id: Int,
    /** Its audio, e.g. `Contents/Artist/Album/01 Title.mp3`. */
    val path: String,
    val title: String,
    val artist: String = "",
    /** Its analysis, e.g. `PIONEER/USBANLZ/P040/0001C81A/ANLZ0000.DAT`. */
    @SerialName("analyze_path") val analyzePath: String = "",
    val artwork: String = "",
) {
    /** How playlists name it among their hashes. */
    val member: String get() = memberOf(id)

    /** Its analysis files: the `.DAT` and, beside it, the `.EXT` and `.2EX` newer players read. */
    val analysisFiles: List<String>
        get() = analyzePath.takeIf { it.isNotEmpty() }?.substringBeforeLast('.')?.let { stem ->
            listOf("DAT", "EXT", "2EX").map { "$stem.$it" }
        }.orEmpty()

    companion object {
        private const val PREFIX = "kept:"
        fun memberOf(id: Int) = "$PREFIX$id"
        fun idOf(member: String): Int? = member.removePrefix(PREFIX).takeIf { member.startsWith(PREFIX) }?.toIntOrNull()
    }
}

@Serializable
data class UsbTrack(val id: Int, val path: String)

@Serializable
data class UsbPlaylist(
    @SerialName("source_id") val sourceId: String? = null,
    val name: String,
    val hashes: List<String>,
    @SerialName("synced_at") val syncedAt: String? = null,
)

@Serializable
data class FileRecord(
    val size: Long,
    val hash: String? = null,
    /** Modification time as the stick reported it right after writing the file. */
    val modified: Long? = null,
)

object UsbStateCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    sealed interface Decoded {
        data class Ok(val state: UsbState) : Decoded

        /** Written by a newer app: never overwrite what we do not understand. */
        data class UnsupportedFormat(val format: Int) : Decoded
        data object Corrupt : Decoded
    }

    fun encode(state: UsbState): String = json.encodeToString(UsbState.serializer(), state)

    fun decode(text: String): Decoded = try {
        val format = json.parseToJsonElement(text).jsonObject["format"]?.jsonPrimitive?.int
        when {
            format == null -> Decoded.Corrupt
            format !in 1..UsbState.FORMAT -> Decoded.UnsupportedFormat(format)
            else -> Decoded.Ok(json.decodeFromString(UsbState.serializer(), text))
        }
    } catch (_: SerializationException) {
        Decoded.Corrupt
    } catch (_: IllegalArgumentException) {
        Decoded.Corrupt
    }
}
