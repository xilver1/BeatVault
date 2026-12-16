package com.beatvault.core.export

import com.beatvault.engine.export.KeptTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** An export the user has confirmed. Enough to start over from nothing, on this run or another. */
@Serializable
data class ExportJob(
    val server: String,
    val userId: String,
    /** The stick, as the user picked it. */
    val usb: String,
    /** The one prepared on the server. It may be gone by now; then it is asked for again. */
    val exportId: String,
    val playlists: List<JobPlaylist>,
    val trackIds: Map<String, Int>,
    val overwriteChangedOutside: Boolean = false,
    /** Delete the tracks that no playlist uses any more. */
    val removeOrphans: Boolean = false,
    /** Another program's tracks on the stick, which stay whatever the playlists say. */
    val kept: List<KeptTrack> = emptyList(),
)

@Serializable
data class JobPlaylist(
    val name: String,
    val hashes: List<String>,
    val sourceId: String?,
    /** When it was last made equal to the server's. Null if this export does. */
    val syncedAt: String? = null,
)

/** Remembers the export in progress, so that closing the app or a dead battery doesn't lose it. */
interface ExportJobStore {
    fun load(): ExportJob?
    fun save(job: ExportJob)
    fun clear()
}

class FileExportJobStore(private val file: File) : ExportJobStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): ExportJob? = try {
        if (file.exists()) json.decodeFromString(ExportJob.serializer(), file.readText()) else null
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    override fun save(job: ExportJob) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(ExportJob.serializer(), job))
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("can't save the export")
        }
    }

    override fun clear() {
        file.delete()
    }
}
