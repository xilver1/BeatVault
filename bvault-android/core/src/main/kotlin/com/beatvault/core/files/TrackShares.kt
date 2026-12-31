package com.beatvault.core.files

import com.beatvault.core.library.Track
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The tracks' own files, brought to the phone to hand to another app: WhatsApp,
 * the mail, Drive… Only the last ones shared are kept; the next share takes their place.
 */
class TrackShares(
    private val files: TrackFiles,
    private val dir: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** What is left free on the phone, besides the files. */
    private val spareBytes: Long = 200L * 1024 * 1024,
) {
    /** They wouldn't fit on the phone. */
    class NoRoomException : IOException("no room")

    /** The files, named as [FileCopies.namesFor] names them; a track gone from the server is left out. */
    suspend fun prepare(tracks: List<Track>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<File> = withContext(io) {
        dir.deleteRecursively()
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("can't make $dir")
        val names = FileCopies.namesFor(tracks)
        val known = tracks.sumOf { it.sizeBytes ?: 0L }
        if (known + spareBytes > dir.usableSpace) throw NoRoomException()
        val out = ArrayList<File>(names.size)
        try {
            names.forEachIndexed { i, file ->
                onProgress(i, names.size)
                ensureActive()
                val opened = files.open(file.hash) ?: return@forEachIndexed
                opened.stream.use { input ->
                    if ((opened.size ?: 0L) + spareBytes > dir.usableSpace) throw NoRoomException()
                    val target = File(dir, file.name)
                    target.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                    out += target
                }
            }
            onProgress(names.size, names.size)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
        out
    }
}
