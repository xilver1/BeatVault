package com.beatvault.app.dj

import android.os.Process
import com.beatvault.app.playback.Pcm
import com.beatvault.app.playback.TrackAudio
import com.beatvault.app.playback.TrackPcm
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel

/**
 * A whole track decoded for a deck, into a file of the phone's cache mapped to memory: a
 * DJ jumps anywhere at once, and seven minutes are some 75 MB that the Java heap could not
 * hold twice. It plays from the start while the rest is still being decoded. A track
 * decoded once stays for the next time, up to [KEPT] of them.
 */
class DecodedTrack private constructor(
    val hash: String,
    override val rate: Int,
    /** The frame where the marks' times start: see [TrackPcm.playerStart]. */
    val playerStart: Int,
    private val file: File,
) : Samples {
    @Volatile override var length: Long = Long.MAX_VALUE
        private set

    /** Chunks of [Pcm.CHUNK] frames ready to be heard, from the start. */
    @Volatile var ready = 0
        private set

    @Volatile var failure: Throwable? = null
        private set

    @Volatile private var chunks = arrayOfNulls<ShortBuffer>(64)
    @Volatile private var closed = false
    private var thread: Thread? = null

    /** What is decoded, 0..1, while the end isn't known: by [durationSecs]. */
    fun progress(durationSecs: Double?): Float = when {
        length != Long.MAX_VALUE -> (ready.toLong() * Pcm.CHUNK / length.toDouble()).toFloat().coerceAtMost(1f)
        durationSecs == null || durationSecs <= 0 -> 0f
        else -> (ready.toLong() * Pcm.CHUNK / (durationSecs * rate)).toFloat().coerceIn(0f, 1f)
    }

    val complete: Boolean get() = length != Long.MAX_VALUE && ready.toLong() * Pcm.CHUNK >= length

    override fun at(frame: Long, side: Int): Float {
        if (frame < 0 || frame >= length) return 0f
        val index = (frame / Pcm.CHUNK).toInt()
        // In this order: what [ready] says is there, [chunks] already has it.
        if (index >= ready) return Float.NaN
        val chunk = chunks[index] ?: return Float.NaN
        return chunk.get(2 * (frame - index.toLong() * Pcm.CHUNK).toInt() + side) / 32_768f
    }

    /** Stops decoding; what was decoded is only kept if it is all there. */
    fun close() {
        closed = true
        thread?.interrupt()
    }

    private fun publish(index: Int, buffer: ShortBuffer) {
        var all = chunks
        if (index >= all.size) {
            all = all.copyOf(maxOf(index + 1, all.size * 2))
        }
        all[index] = buffer
        chunks = all
        ready = index + 1
    }

    /** Decodes what is missing, on a thread of its own. */
    private fun decode(pcm: TrackPcm) {
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE)
            val partial = File(file.path + ".part")
            try {
                RandomAccessFile(partial, "rw").use { raf ->
                    raf.setLength(0)
                    val channel = raf.channel
                    var index = 0L
                    while (!closed) {
                        val shorts = pcm.decode(index)
                        val end = pcm.end
                        if (end != Long.MAX_VALUE && index * Pcm.CHUNK >= end) break
                        val bytes = 4L * Pcm.CHUNK
                        val map = channel.map(FileChannel.MapMode.READ_WRITE, index * bytes, bytes).order(ByteOrder.nativeOrder())
                        map.asShortBuffer().put(shorts)
                        publish(index.toInt(), map.asShortBuffer())
                        if (end != Long.MAX_VALUE && (index + 1) * Pcm.CHUNK >= end) break
                        index++
                    }
                    if (!closed) {
                        length = pcm.end
                        raf.fd.sync()
                    }
                }
                if (!closed) {
                    partial.renameTo(file)
                    File(file.path + DONE).writeText("$rate $playerStart $length")
                } else {
                    partial.delete()
                }
            } catch (e: Exception) {
                if (!closed) failure = e
                partial.delete()
            } finally {
                pcm.close()
            }
        }, "bv-dj-decode").also { it.start() }
    }

    companion object {
        const val KEPT = 8
        private const val STALE_MS = 60 * 60 * 1000L
        private const val DONE = ".done"

        /**
         * Opens a track, from the cache if it was decoded before. Blocks on the network:
         * not on the main thread.
         */
        fun open(dir: File, hash: String, audio: TrackAudio): DecodedTrack {
            dir.mkdirs()
            val file = File(dir, "$hash.pcm")
            val done = File(dir, "$hash.pcm$DONE")
            if (file.exists() && done.exists()) {
                val parts = done.readText().trim().split(" ").mapNotNull { it.toLongOrNull() }
                if (parts.size == 3 && file.length() >= parts[2] * 4) {
                    file.setLastModified(System.currentTimeMillis())
                    return fromCache(hash, file, parts[0].toInt(), parts[1].toInt(), parts[2])
                }
            }
            tidy(dir, keep = hash)
            val pcm = TrackPcm(audio.dataSourceFactory(), TrackAudio.uri(hash))
            return DecodedTrack(hash, pcm.sampleRate, pcm.playerStart, file).also { it.decode(pcm) }
        }

        private fun fromCache(hash: String, file: File, rate: Int, playerStart: Int, length: Long): DecodedTrack {
            val track = DecodedTrack(hash, rate, playerStart, file)
            RandomAccessFile(file, "r").use { raf ->
                val whole = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, length * 4).order(ByteOrder.nativeOrder())
                val count = ((length + Pcm.CHUNK - 1) / Pcm.CHUNK).toInt()
                track.chunks = arrayOfNulls(count)
                for (i in 0 until count) {
                    val from = i * 4 * Pcm.CHUNK
                    val to = minOf(whole.capacity(), from + 4 * Pcm.CHUNK)
                    val slice = whole.duplicate().apply { position(from); limit(to) }.slice().order(ByteOrder.nativeOrder())
                    track.chunks[i] = slice.asShortBuffer()
                }
                track.length = length
                track.ready = count
            }
            return track
        }

        /**
         * The oldest go, but for [keep]'s; and half-done ones from a decoding that was cut,
         * not one the other deck may be doing now.
         */
        private fun tidy(dir: File, keep: String) {
            val stale = System.currentTimeMillis() - STALE_MS
            dir.listFiles { f -> f.name.endsWith(".part") && f.lastModified() < stale }?.forEach { it.delete() }
            val tracks = dir.listFiles { f -> f.name.endsWith(".pcm") && !f.name.startsWith(keep) } ?: return
            tracks.sortedByDescending { it.lastModified() }.drop(KEPT - 1).forEach {
                it.delete()
                File(it.path + DONE).delete()
            }
        }
    }
}
