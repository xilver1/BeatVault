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
) {
    companion object {
        const val FORMAT = 1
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
            format != UsbState.FORMAT -> Decoded.UnsupportedFormat(format)
            else -> Decoded.Ok(json.decodeFromString(UsbState.serializer(), text))
        }
    } catch (_: SerializationException) {
        Decoded.Corrupt
    } catch (_: IllegalArgumentException) {
        Decoded.Corrupt
    }
}
