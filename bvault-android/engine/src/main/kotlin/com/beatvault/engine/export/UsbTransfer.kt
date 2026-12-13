package com.beatvault.engine.export

import com.beatvault.engine.export.ExportPlanner.Kind
import com.beatvault.engine.export.ExportPlanner.Plan
import com.beatvault.engine.export.ExportPlanner.Step
import com.beatvault.engine.export.ExportPlanner.UsbFile
import com.beatvault.engine.hash.ContentHash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import java.io.IOException
import java.io.InputStream

/** Where the files of an export come from. */
fun interface ExportSource {
    /**
     * Throws [FileRefusedException] if the server won't give this file, and any
     * other [IOException] if it can't be reached.
     */
    suspend fun open(path: String): InputStream
}

class FileRefusedException(message: String) : IOException(message)

/**
 * Carries out a [Plan]. At any point where it stops, the stick works: players
 * read it through `export.pdb`, which is replaced only once all the files it
 * mentions are there. Running it again with a new plan picks up where it left off.
 */
class UsbTransfer(
    private val usb: UsbFileSystem,
    private val source: ExportSource,
    private val retryDelayMillis: Long = 2_000,
) {
    data class Progress(val bytesDone: Long, val bytesTotal: Long, val filesDone: Int, val filesTotal: Int)

    /** Files that could not be copied. If there are any, the stick keeps its previous library. */
    data class Result(val failed: List<String>)

    /** @param describe the new `state.json`, given what is known about each rendered file. */
    suspend fun run(
        plan: Plan,
        listing: Map<String, UsbFile>,
        previous: UsbState?,
        describe: (Map<String, FileRecord>) -> UsbState,
        onProgress: (Progress) -> Unit = {},
    ): Result {
        val (leftovers, obsolete) = plan.of(Kind.Delete).partition { it.reason == ExportPlanner.Reason.LeftoverTemp }
        for (step in leftovers) usb.delete(step.path)

        val records = HashMap<String, FileRecord>()
        for (step in plan.of(Kind.Skip)) {
            record(step, listing[step.path], previous)?.let { records[step.path] = it }
        }
        // Deleted at the very end: if that is cut short, the next export knows they are ours.
        for (step in obsolete) previous?.files?.get(step.path)?.let { records[step.path] = it }

        val (commit, writes) = plan.steps.filter { it.kind == Kind.Add || it.kind == Kind.Rewrite }
            .partition { it.path == UsbLayout.EXPORT_PDB }
        val meter = Meter(plan.bytesToWrite, writes.size + commit.size, onProgress)
        val failed = copy(writes, records, meter)
        if (failed.isNotEmpty()) return Result(failed)

        // In hand before announcing it in the pending state.
        val databases = commit.map { it to fetchWithRetries(it) }
        databases.firstOrNull { it.second == null }?.let { return Result(listOf(it.first.path)) }
        for ((step, _) in databases) records[step.path] = FileRecord(step.bytes, stagingHash(step))
        write(UsbLayout.STATE_PENDING, UsbStateCodec.encode(describe(records)).encodeToByteArray())
        for ((step, bytes) in databases) {
            val written = write(step.path, checkNotNull(bytes))
            records[step.path] = FileRecord(written.size, stagingHash(step), written.lastModifiedMillis)
            meter.add(written.size)
            meter.fileDone()
        }
        write(UsbLayout.STATE, UsbStateCodec.encode(describe(records)).encodeToByteArray())
        usb.delete(UsbLayout.STATE_PENDING)

        for (step in obsolete) usb.delete(step.path)
        return Result(emptyList())
    }

    private suspend fun copy(
        steps: List<Step>,
        records: MutableMap<String, FileRecord>,
        meter: Meter,
    ): List<String> = coroutineScope {
        val failed = mutableListOf<String>()
        val ready = fetchAhead(steps)
        for (step in steps) {
            currentCoroutineContext().ensureActive()
            val ahead = ready.receive()
            val written = try {
                if (ahead == null) copyAudio(step, meter) else writeRendered(step, ahead, meter)
            } catch (e: Exception) {
                ready.cancel()
                throw e
            }
            if (written == null) {
                failed += step.path
                // Not a matter of one file or two: don't spend the afternoon trying the rest.
                if (failed.size == MAX_FAILED) {
                    ready.cancel()
                    break
                }
            } else {
                stagingHash(step)?.let { records[step.path] = FileRecord(written.size, it, written.lastModifiedMillis) }
            }
            meter.fileDone()
        }
        failed
    }

    /**
     * Rendered files are small and many, three per track: asking for each only when
     * the previous one is written would spend most of the time waiting. Audio is
     * not fetched ahead (null): it doesn't fit in memory.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun CoroutineScope.fetchAhead(steps: List<Step>): ReceiveChannel<Deferred<kotlin.Result<ByteArray>>?> =
        produce(capacity = AHEAD) {
            val scope = this
            for (step in steps) {
                send(if (step.entry?.source is Source.Staging) scope.async { attempt { fetch(step) } } else null)
            }
        }

    private suspend fun writeRendered(step: Step, ahead: Deferred<kotlin.Result<ByteArray>>, meter: Meter): UsbFile? {
        val bytes = ahead.await().getOrNull() ?: fetchWithRetries(step) ?: return null
        return write(step.path, bytes).also { meter.add(it.size) }
    }

    private suspend fun fetchWithRetries(step: Step): ByteArray? = retrying { fetch(step) }

    private suspend fun fetch(step: Step): ByteArray {
        val bytes = source.open(step.path).use { it.readBytes() }
        val expected = stagingHash(step)
        if (bytes.size.toLong() != step.bytes || (expected != null && ContentHash.fullHash(bytes) != expected)) {
            throw DamagedException(step.path)
        }
        return bytes
    }

    private suspend fun copyAudio(step: Step, meter: Meter): UsbFile? = retrying {
        val start = meter.bytesDone
        try {
            source.open(step.path).use { input -> writeAudio(step, input, meter) }
        } catch (e: Exception) {
            meter.rewindTo(start)
            throw e
        }
    }

    private suspend fun writeAudio(step: Step, input: InputStream, meter: Meter): UsbFile {
        val job = currentCoroutineContext().job
        return usb.write(step.path) { output ->
            val hasher = ContentHash.Hasher()
            val buffer = ByteArray(BUFFER)
            while (true) {
                job.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                hasher.update(buffer, 0, n)
                meter.add(n.toLong())
            }
            val expected = (step.entry?.source as? Source.Raw)?.hash
            if (hasher.length != step.bytes || hasher.finish() != expected) throw DamagedException(step.path)
        }
    }

    private fun write(path: String, bytes: ByteArray): UsbFile = usb.write(path) { it.write(bytes) }

    /**
     * Null if the server keeps refusing the file or sending it damaged, which is
     * this file's problem. One of the stick or the network is everybody's, and throws.
     */
    private suspend fun <T : Any> retrying(block: suspend () -> T): T? {
        var last: IOException? = null
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(retryDelayMillis * attempt)
            try {
                return block()
            } catch (e: UsbException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
        }
        val reason = last
        if (reason is DamagedException || reason is FileRefusedException) return null
        throw checkNotNull(reason)
    }

    private suspend fun <T> attempt(block: suspend () -> T): kotlin.Result<T> = try {
        kotlin.Result.success(block())
    } catch (e: IOException) {
        kotlin.Result.failure(e)
    }

    private fun stagingHash(step: Step): String? = (step.entry?.source as? Source.Staging)?.hash

    private fun record(step: Step, file: UsbFile?, previous: UsbState?): FileRecord? = when {
        // Remember what we wrote, not what is there now, so it is noticed next time too.
        step.reason == ExportPlanner.Reason.ChangedOutside -> previous?.files?.get(step.path)
        file == null -> null
        else -> stagingHash(step)?.let { FileRecord(file.size, it, file.lastModifiedMillis) }
    }

    private class DamagedException(path: String) : IOException("$path arrived damaged")

    private class Meter(private val bytes: Long, private val files: Int, private val report: (Progress) -> Unit) {
        var bytesDone = 0L
            private set
        private var filesDone = 0

        fun add(count: Long) = report { bytesDone += count }
        fun rewindTo(count: Long) = report { bytesDone = count }
        fun fileDone() = report { filesDone++ }

        private inline fun report(change: () -> Unit) {
            change()
            report(Progress(bytesDone, bytes, filesDone, files))
        }
    }

    private companion object {
        const val ATTEMPTS = 3
        const val MAX_FAILED = 10
        const val AHEAD = 4
        const val BUFFER = 256 * 1024
    }
}
