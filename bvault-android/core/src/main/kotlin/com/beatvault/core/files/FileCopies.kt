package com.beatvault.core.files

import com.beatvault.core.library.Track
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream

/*
 * Copies of the tracks' own files to a folder the user picks: the file as it was
 * uploaded or downloaded, byte for byte, named by its title. Nothing of the
 * analysis goes with it, and a track needn't be analyzed. Unlike the USB export,
 * which makes a rekordbox library, this is only the files.
 */

/** One file to copy: the track, and the name it takes in the folder. */
@Serializable
data class FileToCopy(val hash: String, val name: String)

/** What the user asked to copy, kept until it is done, so that closing the app doesn't lose it. */
@Serializable
data class FileCopyJob(
    /** The folder the user picked, as Android gave it. */
    val folder: String,
    /** A folder inside it for a playlist, by its name; null for tracks from the library. */
    val subfolder: String?,
    val files: List<FileToCopy>,
    /** How many of [files] are done, copied or not. */
    val done: Int = 0,
    val copied: Int = 0,
    /** Already in the folder, the same size: not copied again. */
    val alreadyThere: Int = 0,
    val failed: List<String> = emptyList(),
    /** The name being written when the app stopped: half a file, to start again. */
    val writing: String? = null,
)

sealed interface FileCopyStatus {
    data object Idle : FileCopyStatus

    data class Copying(val done: Int, val total: Int) : FileCopyStatus

    /** The server can't be reached: it goes on by itself when it can. */
    data class Waiting(val done: Int, val total: Int) : FileCopyStatus

    /** All asked for has ended. [failed] are the titles that couldn't be copied. */
    data class Done(val copied: Int, val failed: List<String>, val folderGone: Boolean = false) : FileCopyStatus
}

/** A folder to write into, as the phone's storage, an SD card, a USB stick or a cloud app gives it. */
interface CopyFolder {
    /** A folder with this name inside, made if it isn't there. */
    fun folder(name: String): CopyFolder

    /** The size of the file with this name, or null if there is none. */
    fun sizeOf(name: String): Long?

    /**
     * Writes a new file with this name. A [FolderGoneException] if the folder
     * refuses it; any other [IOException] comes from reading [from].
     */
    fun write(name: String, from: InputStream)

    fun delete(name: String)
}

/** The folder is gone, is full, or the app may no longer write in it. */
class FolderGoneException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** A track's own file, from the server. */
fun interface TrackFiles {
    /** Null if the server has no such track for this user any more. */
    suspend fun open(hash: String): Opened?

    class Opened(val size: Long?, val stream: InputStream)
}

class ServerTrackFiles(private val api: SessionApi) : TrackFiles {
    override suspend fun open(hash: String): TrackFiles.Opened? = when (val answer = api.call { trackFile(hash) }) {
        is Outcome.Success -> TrackFiles.Opened(answer.value.contentLength().takeIf { it >= 0 }, answer.value.byteStream())
        is Outcome.Failure -> if (answer.error == AppError.NotFound) null else throw IOException(answer.error.toString())
    }
}

interface FileCopyJobs {
    fun load(): List<FileCopyJob>
    fun save(jobs: List<FileCopyJob>)
}

class StoredFileCopyJobs(private val file: File) : FileCopyJobs {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<FileCopyJob> = try {
        if (file.exists()) json.decodeFromString(Stored.serializer(), file.readText()).jobs else emptyList()
    } catch (_: IOException) {
        emptyList()
    } catch (_: SerializationException) {
        emptyList()
    }

    override fun save(jobs: List<FileCopyJob>) {
        if (jobs.isEmpty()) {
            file.delete()
            return
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(Stored.serializer(), Stored(jobs)))
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("can't save the copies")
        }
    }

    @Serializable
    private class Stored(val jobs: List<FileCopyJob>)
}

class FileCopies(
    private val jobs: FileCopyJobs,
    private val files: TrackFiles,
    private val folderAt: (String) -> CopyFolder,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Before trying again a server that didn't answer. */
    private val retryMillis: Long = 15_000,
) {
    private val lock = Any()

    private val _status = MutableStateFlow(jobs.load().let { if (it.isEmpty()) FileCopyStatus.Idle else progress(it, waiting = false) })
    val status: StateFlow<FileCopyStatus> = _status.asStateFlow()

    /** One copy at a time: two at once into one folder would pick the same names. */
    private val running = Mutex()

    /** How this run has gone, for when it ends: added to while there is more. */
    private var copied = 0
    private var failed = emptyList<String>()
    private var folderGone = false

    /** Queues the copy of [tracks]; [runPending] does it. */
    fun add(folder: String, subfolder: String?, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val job = FileCopyJob(folder, subfolder?.let(::safeName), namesFor(tracks))
        synchronized(lock) {
            val all = jobs.load() + job
            jobs.save(all)
            _status.value = progress(all, waiting = false)
        }
    }

    /** Copies what is queued, also what is added meanwhile, until none is left. */
    suspend fun runPending() = running.withLock {
        while (true) {
            val job = synchronized(lock) { jobs.load().firstOrNull() } ?: break
            copy(job)
            synchronized(lock) {
                jobs.save(jobs.load().drop(1))
            }
        }
        if (_status.value !is FileCopyStatus.Done && _status.value != FileCopyStatus.Idle) {
            _status.value = FileCopyStatus.Done(copied, failed, folderGone)
            copied = 0
            failed = emptyList()
            folderGone = false
        }
    }

    /** The user has seen how it ended. */
    fun dismiss() {
        _status.update { if (it is FileCopyStatus.Done) FileCopyStatus.Idle else it }
    }

    private suspend fun copy(start: FileCopyJob) = withContext(io) {
        var job = start
        val folder = try {
            folderAt(job.folder).let { root -> job.subfolder?.let(root::folder) ?: root }
        } catch (_: IOException) {
            return@withContext gone(job)
        }
        job.writing?.let { half ->
            runCatching { folder.delete(half) }
            job = job.copy(writing = null)
        }
        while (job.done < job.files.size) {
            val file = job.files[job.done]
            job = try {
                copyOne(job, file, folder)
            } catch (_: FolderGoneException) {
                return@withContext gone(job)
            }
            save(job)
        }
        copied += job.copied + job.alreadyThere
        failed = failed + job.failed
    }

    private suspend fun copyOne(job: FileCopyJob, file: FileToCopy, folder: CopyFolder): FileCopyJob {
        while (true) {
            val opened = try {
                files.open(file.hash)
            } catch (_: IOException) {
                waitForServer()
                continue
            } ?: return job.copy(done = job.done + 1, failed = job.failed + file.name)
            val written = opened.stream.use { stream ->
                val name = when (val place = placeFor(folder, file.name, opened.size)) {
                    null -> return job.copy(done = job.done + 1, alreadyThere = job.alreadyThere + 1)
                    else -> place
                }
                save(job.copy(writing = name))
                try {
                    folder.write(name, stream)
                    true
                } catch (e: FolderGoneException) {
                    throw e
                } catch (_: IOException) {
                    // The server stopped in the middle: half a file is no file.
                    runCatching { folder.delete(name) }
                    false
                }
            }
            if (written) return job.copy(done = job.done + 1, copied = job.copied + 1, writing = null)
            waitForServer()
        }
    }

    /**
     * The name to write it with; null if it is there already, the same size. A
     * different file with the name is never written over: it takes «(2)».
     */
    private fun placeFor(folder: CopyFolder, name: String, size: Long?): String? {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = name
        var n = 2
        while (true) {
            val there = folder.sizeOf(candidate) ?: return candidate
            if (size != null && there == size) return null
            candidate = "$stem ($n)$ext"
            n++
        }
    }

    private suspend fun waitForServer() {
        _status.value = progress(synchronized(lock) { jobs.load() }, waiting = true)
        delay(retryMillis)
    }

    private fun save(job: FileCopyJob) = synchronized(lock) {
        val all = listOf(job) + jobs.load().drop(1)
        jobs.save(all)
        _status.value = progress(all, waiting = false)
    }

    private fun gone(job: FileCopyJob) {
        folderGone = true
        failed = failed + job.files.drop(job.done).map { it.name }
        copied += job.copied + job.alreadyThere
    }

    private fun progress(all: List<FileCopyJob>, waiting: Boolean): FileCopyStatus {
        val done = all.sumOf { it.done }
        val total = all.sumOf { it.files.size }
        return if (waiting) FileCopyStatus.Waiting(done, total) else FileCopyStatus.Copying(done, total)
    }

    companion object {
        /** The longest name most folders take is 255; some room is left for « (2)». */
        private const val MAX_NAME = 180

        /** What no folder on Android, Windows or a USB stick takes in a name. */
        private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /**
         * «Title.flac»: the track's title as the library shows it, which for an
         * uploaded file is its name as it was, and its own extension. Two with the
         * same name become «Title (2).flac».
         */
        fun namesFor(tracks: List<Track>): List<FileToCopy> {
            val taken = HashSet<String>()
            return tracks.distinctBy { it.hash }.map { track ->
                val stem = safeName(track.title?.takeIf { it.isNotBlank() } ?: track.hash)
                val ext = track.format?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "mp3"
                var name = "$stem.$ext"
                var n = 2
                while (!taken.add(name.lowercase())) name = "$stem (${n++}).$ext"
                FileToCopy(track.hash, name)
            }
        }

        fun safeName(text: String): String {
            val clean = text.replace(forbidden, "_").trim().trimEnd('.', ' ')
            val short = if (clean.length > MAX_NAME) clean.take(MAX_NAME).trimEnd('.', ' ') else clean
            return short.ifEmpty { "_" }
        }
    }
}
