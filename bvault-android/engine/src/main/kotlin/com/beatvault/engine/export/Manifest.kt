package com.beatvault.engine.export

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

/**
 * The export-builder's description of a complete USB (`bvault-manifest` crate,
 * OpenAPI `Manifest`). Every file the stick must hold and where its bytes come from.
 */
@Serializable
data class Manifest(val entries: List<ManifestEntry>)

@Serializable
data class ManifestEntry(
    @SerialName("usb_path") val usbPath: String,
    val size: Long,
    val source: Source,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface Source {
    /** Rendered by the server (PDB, ANLZ, device library…). [hash] = xxh3 of the whole file (M7). */
    @Serializable
    @SerialName("staging")
    data class Staging(val hash: String? = null) : Source

    /** Original audio, `Contents/{hash}.{ext}`. [hash] = track identity (1 MiB sample + length). */
    @Serializable
    @SerialName("raw")
    data class Raw(val hash: String) : Source
}

/** Paths the export layout uses (technical design §10.2). */
object UsbLayout {
    const val CONTENTS = "Contents/"
    const val ANLZ = "PIONEER/USBANLZ/"
    const val DEVICE_LIBRARY_BACKUP = "PIONEER/DeviceLibBackup/"
    const val EXPORT_PDB = "PIONEER/rekordbox/export.pdb"
    const val STATE = "BVAULT/state.json"
    const val STATE_PENDING = "BVAULT/state.json.pending"
    const val TMP_SUFFIX = ".bvault-tmp"

    /** What both the CDJ-2000 and the XDJ-700 read (technical design §16.1). */
    private val PLAYABLE = setOf("mp3", "m4a", "aac", "wav", "aif", "aiff")

    fun isPlayable(path: String): Boolean = path.substringAfterLast('.').lowercase() in PLAYABLE

    /** Where the server puts the analysis of track [id]; its `.EXT` and `.2EX` go beside it. */
    fun analysisOf(id: Int): String = "${ANLZ}P%03d/%08X/ANLZ0000.DAT".format((id / 256) % 1000, id)

    /** Of an analysis file, which is in a folder named after it. */
    fun trackIdOf(anlzPath: String): Int? = anlzPath.substringBeforeLast('/').substringAfterLast('/').toIntOrNull(16)

    private val OWN_FILES = Regex("""Contents/[0-9a-f]{16}\.\w+|PIONEER/USBANLZ/P\d{3}/[0-9A-F]{8}/ANLZ0000\.\w+""")

    /**
     * Files BeatVault may delete when nothing references them. Only with the names it
     * gives: other programs keep their music in `Contents/` too.
     */
    fun isManagedForCleanup(path: String): Boolean = OWN_FILES.matches(path)
}
