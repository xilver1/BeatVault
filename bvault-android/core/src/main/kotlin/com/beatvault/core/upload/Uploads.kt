package com.beatvault.core.upload

import android.content.ContentResolver
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/** A file the user chose, in the phone or in any app that offers its own, like Drive. */
class PickedFile(
    val name: String,
    /** Null if whoever offers it doesn't know. */
    val size: Long?,
    /** May have to download it first. */
    val open: () -> InputStream,
)

fun interface FilePicker {
    /** Null if it can't be read, as when it was deleted meanwhile. */
    fun file(uri: String): PickedFile?
}

class ContentFiles(private val resolver: ContentResolver) : FilePicker {
    override fun file(uri: String): PickedFile? = try {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        resolver.query(uri.toUri(), columns, null, null, null)?.use { row ->
            if (!row.moveToFirst()) return@use null
            PickedFile(
                name = row.getString(0).orEmpty(),
                size = if (row.isNull(1)) null else row.getLong(1).takeIf { it > 0 },
                open = { resolver.openInputStream(uri.toUri()) ?: throw IOException("nothing to read") },
            )
        }
    } catch (_: SecurityException) {
        null // the permission is gone
    } catch (_: IllegalArgumentException) {
        null
    }
}

data class FileUpload(val id: Long, val name: String, val state: State) {
    sealed interface State {
        data object Waiting : State
        data object Uploading : State
        data object Done : State
        data class Failed(val why: Problem) : State
    }

    sealed interface Problem {
        /** The server can't analyze that format. */
        data object Unsupported : Problem
        data object TooLarge : Problem
        data object Unreadable : Problem
        data class Server(val error: AppError) : Problem
    }

    val isActive get() = state == State.Waiting || state == State.Uploading
}

/** Files on their way from the phone to the library, one at a time. They stop if the app is closed. */
interface Uploads {
    val uploads: StateFlow<List<FileUpload>>

    /** Adds the files at [uris], to the playlist called [playlist] too if there is one. */
    fun start(uris: List<String>, playlist: String?)

    /** Forgets those that have ended. */
    fun clearEnded()
}

class ServerUploads(
    private val api: SessionApi,
    private val playlists: PlaylistRepository,
    private val files: FilePicker,
    private val scope: CoroutineScope,
) : Uploads {
    private val _uploads = MutableStateFlow(emptyList<FileUpload>())
    override val uploads: StateFlow<List<FileUpload>> = _uploads.asStateFlow()

    private val ids = AtomicLong()
    private val turn = Mutex()

    override fun start(uris: List<String>, playlist: String?) {
        scope.launch {
            val chosen = withContext(Dispatchers.IO) { uris.map(files::file) }
                .map { it to FileUpload(ids.incrementAndGet(), it?.name.orEmpty(), FileUpload.State.Waiting) }
            _uploads.update { it + chosen.map { (_, upload) -> upload } }
            turn.withLock {
                for ((file, upload) in chosen) {
                    upload.becomes(FileUpload.State.Uploading)
                    val problem = send(file, playlist)
                    upload.becomes(if (problem == null) FileUpload.State.Done else FileUpload.State.Failed(problem))
                }
            }
        }
    }

    override fun clearEnded() = _uploads.update { all -> all.filter { it.isActive } }

    private fun FileUpload.becomes(state: FileUpload.State) =
        _uploads.update { all -> all.map { if (it.id == id) it.copy(state = state) else it } }

    private suspend fun send(file: PickedFile?, playlist: String?): FileUpload.Problem? {
        if (file == null) return FileUpload.Problem.Unreadable
        val extension = file.name.substringAfterLast('.', "").lowercase()
        if (extension !in SUPPORTED) return FileUpload.Problem.Unsupported
        if (file.size != null && file.size > MAX_BYTES) return FileUpload.Problem.TooLarge

        val content = FileBody(file)
        val title = MultipartBody.Part.createFormData("title", file.name.substringBeforeLast('.'))
        // Only its extension matters, and a header can't hold every name.
        val part = MultipartBody.Part.createFormData("file", "track.$extension", content)
        return when (val uploaded = api.call { upload(title, part) }) {
            is Outcome.Failure -> when {
                content.unreadable -> FileUpload.Problem.Unreadable
                (uploaded.error as? AppError.Server)?.code == 413 -> FileUpload.Problem.TooLarge
                else -> FileUpload.Problem.Server(uploaded.error)
            }
            is Outcome.Success -> {
                if (playlist == null) return null
                val added = playlists.createOrExtend(playlist, listOf(uploaded.value.hash))
                (added as? Outcome.Failure)?.let { FileUpload.Problem.Server(it.error) }
            }
        }
    }

    private companion object {
        val SUPPORTED = setOf("mp3", "flac", "wav", "aiff", "aif", "m4a", "aac")

        /** The server takes no more in one request. */
        const val MAX_BYTES = 200L * 1024 * 1024
    }
}

private class FileBody(private val file: PickedFile) : RequestBody() {
    /** The file failed, and not the connection: OkHttp reports both the same way. */
    @Volatile
    var unreadable = false
        private set

    override fun contentType() = "application/octet-stream".toMediaType()

    override fun contentLength() = file.size ?: -1

    override fun writeTo(sink: BufferedSink) {
        val source = reading { file.open().source() }
        source.use {
            while (reading { it.read(sink.buffer, CHUNK) } != -1L) sink.emitCompleteSegments()
        }
    }

    private fun <T> reading(action: () -> T): T = try {
        action()
    } catch (e: IOException) {
        unreadable = true
        throw e
    } catch (e: SecurityException) {
        unreadable = true
        throw IOException(e) // OkHttp would let it crash the app
    }

    private companion object {
        const val CHUNK = 64L * 1024
    }
}
