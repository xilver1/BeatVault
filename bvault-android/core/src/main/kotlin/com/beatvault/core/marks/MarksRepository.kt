package com.beatvault.core.marks

import com.beatvault.core.network.AppError
import com.beatvault.core.network.MarksChangeDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Hot cues and beat grids. Changes are kept on the phone until the server has them. */
interface MarksRepository {
    /** Null until they are known. */
    fun marks(hash: String): Flow<TrackMarks?>

    /** Brings those of a track up to date. On failure, and until then, the ones on the phone stay. */
    suspend fun refresh(hash: String): Outcome<Unit>

    /**
     * Changes them on the phone, at once; [sync] takes them to the server. Says how they
     * were. One change at a time, each on top of the one before.
     */
    suspend fun edit(hash: String, change: (TrackMarks) -> Marks): TrackMarks

    /** Sends what is waiting. Fails if something has to wait longer. */
    suspend fun sync(): Outcome<Unit>

    suspend fun clear()
}

/** One small file for each track: seldom more than a few dozen, and nothing to migrate. */
class FileMarksRepository(
    private val api: SessionApi,
    private val folder: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Someone changed the tempo of a track. */
    private val onTempo: suspend (hash: String, bpm: Double) -> Unit = { _, _ -> },
) : MarksRepository {

    @Serializable
    private data class Stored(
        /** Of the server's copy, which is [base]. */
        val version: Int,
        val base: Marks,
        /** What the user wants, while the server doesn't have it. */
        val pending: Marks? = null,
        val analyzed: Grid? = null,
        val playerLagMs: Double = 0.0,
    ) {
        fun toModel() = TrackMarks(pending ?: base, analyzed, playerLagMs)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val known = MutableStateFlow(emptyMap<String, Stored>())

    /** Over each change to what is stored; never while waiting for the server. */
    private val writing = Mutex()
    private val sending = Mutex()

    override fun marks(hash: String): Flow<TrackMarks?> = known
        .map { it[hash]?.toModel() }
        .onStart { writing.withLock { load(hash) } }
        .distinctUntilChanged()

    override suspend fun refresh(hash: String): Outcome<Unit> = when (val answer = api.call { marks(hash) }) {
        is Outcome.Failure -> answer
        is Outcome.Success -> {
            val server = answer.value
            val marks = Marks(server.grid?.toModel(), server.cues.map { it.toModel() })
            writing.withLock {
                val old = load(hash)
                // Asked before a change that has arrived since: this answer is older.
                if (old != null && old.version > server.version) return@withLock
                val pending = old?.pending?.let { merge(old.base, it, marks) }?.takeIf { it != marks }
                store(hash, Stored(server.version, marks, pending, server.analyzed?.toModel(), server.playerLagMs))
            }
            Outcome.Success(Unit)
        }
    }

    override suspend fun edit(hash: String, change: (TrackMarks) -> Marks): TrackMarks {
        val (old, new) = writing.withLock {
            val old = load(hash) ?: Stored(version = 0, base = Marks())
            val marks = change(old.toModel())
            old.toModel() to old.copy(pending = marks.takeIf { it != old.base }).also { store(hash, it) }.toModel()
        }
        new.grid?.bpm?.takeIf { it != old.grid?.bpm }?.let { onTempo(hash, it) }
        return old
    }

    override suspend fun sync(): Outcome<Unit> = sending.withLock {
        var result: Outcome<Unit> = Outcome.Success(Unit)
        val hashes = withContext(io) { folder.list().orEmpty().map { it.removeSuffix(SUFFIX) } }
        for (hash in hashes) {
            val sent = send(hash)
            if (sent is Outcome.Failure) result = sent
        }
        result
    }

    private suspend fun send(hash: String): Outcome<Unit> {
        repeat(MAX_CONFLICTS) {
            val stored = writing.withLock { load(hash) }
            val marks = stored?.pending ?: return Outcome.Success(Unit)
            val change = MarksChangeDto(stored.version, marks.grid?.toDto(), marks.cues.map { it.toDto() })
            when (val answer = api.call { saveMarks(hash, change) }) {
                is Outcome.Success -> {
                    writing.withLock {
                        // It may have changed again meanwhile.
                        load(hash)?.let { now ->
                            store(hash, now.copy(version = answer.value.version, base = marks, pending = now.pending?.takeIf { it != marks }))
                        }
                    }
                    return Outcome.Success(Unit)
                }
                is Outcome.Failure -> when (answer.error) {
                    is AppError.Conflict -> (refresh(hash) as? Outcome.Failure)?.let { return it }
                    // No longer in the library, or nothing the server will ever take.
                    AppError.NotFound, is AppError.BadRequest -> {
                        writing.withLock { forget(hash) }
                        return Outcome.Success(Unit)
                    }
                    else -> return answer
                }
            }
        }
        return Outcome.Failure(AppError.Conflict("marks"))
    }

    override suspend fun clear() = writing.withLock {
        withContext(io) { folder.deleteRecursively() }
        known.value = emptyMap()
    }

    private fun file(hash: String) = File(folder, hash + SUFFIX)

    private suspend fun load(hash: String): Stored? = known.value[hash] ?: withContext(io) {
        try {
            json.decodeFromString(Stored.serializer(), file(hash).readText())
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }?.also { found -> known.update { it + (hash to found) } }

    private suspend fun store(hash: String, marks: Stored) {
        known.update { it + (hash to marks) }
        withContext(io) {
            folder.mkdirs()
            val file = file(hash)
            val tmp = File(folder.path + ".tmp")
            try {
                tmp.writeText(json.encodeToString(Stored.serializer(), marks))
                if (!tmp.renameTo(file)) tmp.copyTo(file, overwrite = true)
            } catch (_: IOException) {
                // No room left. It still lives until the app closes, and may be sent before.
            }
        }
    }

    private suspend fun forget(hash: String) {
        known.update { it - hash }
        withContext(io) { file(hash).delete() }
    }

    private companion object {
        const val SUFFIX = ".json"
        const val MAX_CONFLICTS = 3
    }
}
