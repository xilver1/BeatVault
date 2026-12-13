package com.beatvault.core.downloads

import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.upload.FileUpload
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Songs on their way to the library, counted together from when the first one starts until
 * all have ended. The server doesn't say how far each one is, but this does say how many are left.
 */
data class Transfers(
    val active: Int = 0,
    val ready: Int = 0,
    val failed: Int = 0,
    /** The one being brought now, if it is known. */
    val current: String? = null,
) {
    val ended get() = ready + failed
    val total get() = active + ended
    val isActive get() = active > 0

    operator fun plus(other: Transfers) =
        Transfers(active + other.active, ready + other.ready, failed + other.failed, current ?: other.current)
}

/** Remembers which downloads are being counted, so that a closed app can still say how they ended. */
interface CountedDownloads {
    fun load(): Set<Long>
    fun save(jobIds: Set<Long>)
}

class FileCountedDownloads(private val file: File) : CountedDownloads {
    override fun load(): Set<Long> = try {
        if (file.exists()) file.readLines().mapNotNullTo(HashSet()) { it.toLongOrNull() } else emptySet()
    } catch (_: IOException) {
        emptySet()
    }

    override fun save(jobIds: Set<Long>) {
        try {
            if (jobIds.isEmpty()) file.delete() else file.writeText(jobIds.joinToString("\n"))
        } catch (_: IOException) {
            // Only the count is lost.
        }
    }
}

/** The one place that knows how downloads and uploads are going, for the whole app and its notification. */
class DownloadMonitor(
    private val downloads: Downloads,
    private val uploads: StateFlow<List<FileUpload>>,
    private val counted: CountedDownloads,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val jobs = MutableStateFlow<Transfers?>(null)
    private val files = MutableStateFlow<Transfers?>(null)
    private var fileIds = emptySet<Long>()

    /** Null if there is nothing to tell. Once all have ended it stays until [dismiss]. */
    val now: Transfers?
        get() {
            countFiles()
            return listOfNotNull(files.value, jobs.value).reduceOrNull(Transfers::plus)
        }

    /** Every value [now] takes. */
    val transfers: Flow<Transfers?> = combine(jobs, files, uploads) { _, _, _ -> now }.distinctUntilChanged()

    /** Like the downloads: from the first until all have ended. The list keeps those of before. */
    @Synchronized
    private fun countFiles() {
        val all = uploads.value
        val active = all.filter { it.isActive }
        val going = files.value?.isActive == true
        if (active.isEmpty() && !going) return
        fileIds = (if (going) fileIds else emptySet()) + active.map { it.id }
        val batch = all.filter { it.id in fileIds }
        files.value = Transfers(
            active = active.size,
            ready = batch.count { it.state == FileUpload.State.Done },
            failed = batch.count { it.state is FileUpload.State.Failed },
            current = active.find { it.state == FileUpload.State.Uploading }?.name?.ifEmpty { null },
        ).takeIf { it.total > 0 }
    }

    private val turn = Mutex()
    private var jobIds: Set<Long>? = null
    private val lookNow = Channel<Unit>(Channel.CONFLATED)

    /** The screen and the notification both ask; one answer does for the two. */
    private var latest: Answer? = null
    private val asked = AtomicInteger()

    private class Answer(val to: Int, val at: TimeMark, val outcome: Outcome<Unit>)

    /** There may be new ones: the user has just asked for them. */
    fun look() {
        asked.incrementAndGet()
        lookNow.trySend(Unit)
    }

    suspend fun check(): Outcome<Unit> = turn.withLock {
        val question = asked.get()
        latest?.takeIf { it.to == question && it.at.elapsedNow() < FRESH_FOR }?.outcome
            ?: ask().also { latest = Answer(question, time.markNow(), it) }
    }

    private suspend fun ask(): Outcome<Unit> {
        val known = jobIds ?: counted.load()
        // Enough for all those counted to be there, whether they have ended or not.
        var found = downloads.recent(known.size + Downloads.RECENT)
        if (found is Outcome.Success && found.value.size >= Downloads.RECENT && found.value.all { it.stage.isActive }) {
            found = downloads.recent(Downloads.ALL)
        }
        return when (found) {
            is Outcome.Failure -> {
                if (found.error == AppError.Unauthorized) forget()
                found
            }
            is Outcome.Success -> {
                count(known, found.value)
                Outcome.Success(Unit)
            }
        }
    }

    private fun count(known: Set<Long>, found: List<Download>) {
        val batch = found.filter { it.stage.isActive || it.jobId in known }
        if (batch.isEmpty()) {
            remember(emptySet())
            jobs.update { it?.takeUnless(Transfers::isActive) }
            return
        }
        val active = batch.filter { it.stage.isActive }
        remember(if (active.isEmpty()) emptySet() else batch.mapTo(HashSet()) { it.jobId })
        jobs.value = Transfers(
            active = active.size,
            // In the library, even if it could not be analyzed.
            ready = batch.count { it.stage == DownloadStage.Ready || it.stage == DownloadStage.AnalysisFailed },
            failed = batch.count { it.stage == DownloadStage.Failed },
            current = active.find { it.stage == DownloadStage.Downloading }?.title,
        )
    }

    private fun remember(ids: Set<Long>) {
        if (ids != jobIds) counted.save(ids)
        jobIds = ids
    }

    /** The user has been told how they ended. */
    fun dismiss() {
        if (now?.isActive == true) return
        jobs.value = null
        files.value = null
    }

    /** For when the session ends: the next one may be of someone else. */
    suspend fun clear() = turn.withLock { forget() }

    private fun forget() {
        remember(emptySet())
        asked.incrementAndGet()
        jobs.value = null
        files.value = null
    }

    /** Keeps the downloads in [transfers] up to date until cancelled. Without any on its way, it waits for [look]. */
    suspend fun follow() {
        while (true) {
            val result = check()
            val wait = when {
                (result as? Outcome.Failure)?.error == AppError.Unauthorized -> null
                result is Outcome.Failure -> RETRY_EVERY
                jobs.value?.isActive == true -> LOOK_EVERY
                else -> null
            }
            if (wait == null) lookNow.receive() else withTimeoutOrNull(wait) { lookNow.receive() }
        }
    }

    enum class End {
        AllEnded,

        /** Nothing moves: most likely they are in someone's queue on Soulseek, which can take hours. */
        Stalled,
        SignedOut,
    }

    /** Follows them all until there is no more to tell for now. [now] says how they ended. */
    suspend fun followToTheEnd(onChange: suspend (Transfers) -> Unit): End {
        var last: Transfers? = null
        var still = Duration.ZERO
        while (true) {
            val result = check()
            if ((result as? Outcome.Failure)?.error == AppError.Unauthorized) return End.SignedOut
            val now = this.now ?: Transfers()
            if (now != last) {
                still = Duration.ZERO
                last = now
                if (now.isActive) onChange(now)
            }
            if (!now.isActive && result is Outcome.Success) return End.AllEnded
            if (still >= STALLED_AFTER && uploads.value.none { it.isActive }) return End.Stalled
            delay(LOOK_EVERY)
            still += LOOK_EVERY
        }
    }

    internal companion object {
        val LOOK_EVERY = 3.seconds
        val FRESH_FOR = 2.seconds
        val RETRY_EVERY = 10.seconds
        val STALLED_AFTER = 10.minutes
    }
}
