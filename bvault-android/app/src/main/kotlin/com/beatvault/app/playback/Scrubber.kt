package com.beatvault.app.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Lets a track be heard while a finger moves it, as a record under the hand: so the exact
 * place of a beat can be found by ear. Times are the player's. Main thread only.
 */
interface Scrubber {
    /** [exact] if it is heard as fast as it moves; otherwise, it plays on from wherever it is put. */
    fun start(hash: String, timeMs: Double, exact: Boolean)

    /** It may be moved soon from there: opening it takes longer than a finger is willing to wait. */
    fun prepare(hash: String, timeMs: Double)
    fun move(timeMs: Double)
    fun stop()

    /** Lets go of everything it has open. */
    fun release()
}

@OptIn(UnstableApi::class)
class TrackScrubber(private val audio: TrackAudio) : Scrubber {
    private var turntable: Turntable? = null

    override fun start(hash: String, timeMs: Double, exact: Boolean) = open(hash).play(timeMs, exact)
    override fun prepare(hash: String, timeMs: Double) = open(hash).move(timeMs)

    private fun open(hash: String): Turntable {
        turntable?.takeIf { it.hash == hash }?.let { return it }
        turntable?.close()
        return Turntable(hash) { TrackPcm(audio.dataSourceFactory(), TrackAudio.uri(hash)) }.also { turntable = it }
    }

    override fun move(timeMs: Double) { turntable?.move(timeMs) }
    override fun stop() { turntable?.lift() }
    override fun release() {
        turntable?.close()
        turntable = null
    }
}

/** One track, open. What is decoded stays a while, for the next time it is touched. */
private class Turntable(val hash: String, open: () -> TrackPcm) {
    private val decoder = HandlerThread("scrub-decoder", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val handler = Handler(decoder.looper)
    private val chunks = ConcurrentHashMap<Long, ShortArray>()
    private var pcm: TrackPcm? = null

    @Volatile private var playerStart = 0
    @Volatile private var sampleRate = 0
    @Volatile private var wantedMs = 0.0
    @Volatile private var platter: Platter? = null
    @Volatile private var closed = false
    @Volatile private var held = false
    @Volatile private var exact = true

    /** In frames. What this phone turned out to need is kept for the next time. */
    @Volatile private var waiting = 6 * BLOCK

    init {
        handler.post {
            attempt {
                val pcm = open().also { pcm = it }
                // Some files only say their sample rate once something is decoded.
                chunks[0] = pcm.decode(0)
                playerStart = pcm.playerStart
                sampleRate = pcm.sampleRate
                if (held) spin()
                fill()
            }
        }
    }

    private fun frameAt(timeMs: Double) = timeMs * sampleRate / 1000 + playerStart

    fun play(timeMs: Double, exact: Boolean) {
        this.exact = exact
        held = true
        wantedMs = timeMs
        // Otherwise, as soon as it is open.
        if (sampleRate != 0) spin()
        look()
    }

    fun move(timeMs: Double) {
        wantedMs = timeMs
        platter?.target = frameAt(timeMs)
        look()
    }

    @Synchronized
    fun lift() {
        held = false
        platter?.released = true
        platter = null
    }

    fun close() {
        lift()
        closed = true
        handler.removeCallbacksAndMessages(null)
        handler.post {
            attempt { pcm?.close() }
            decoder.quit()
        }
    }

    // ---- sound

    @Synchronized
    private fun spin() {
        if (platter != null || !held) return
        // At its own rate, the phone has the shortest way to the speaker.
        val rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        val platter = Platter(sampleRate, rate, { chunks[it] }, frameAt(wantedMs), exact).also { this.platter = it }
        thread(name = "scrub", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            attempt { sound(platter, rate) }
        }
    }

    private fun sound(platter: Platter, sampleRate: Int) {
        val format = AudioFormat.Builder().setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setAudioFormat(format)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(AudioTrack.getMinBufferSize(sampleRate, format.channelMask, format.encoding))
            .build()
        try {
            // The less there is waiting, the closer the sound is to the finger. As little as it takes.
            track.setBufferSizeInFrames(waiting)
            var hiccups = 0
            track.play()
            val block = ShortArray(2 * BLOCK)
            while (!(platter.released && platter.isSilent)) {
                platter.render(block, BLOCK)
                if (track.write(block, 0, block.size) < 0) break
                if (track.underrunCount > hiccups) {
                    hiccups = track.underrunCount
                    waiting = track.setBufferSizeInFrames(track.bufferSizeInFrames + 2 * BLOCK).coerceAtLeast(waiting)
                }
            }
            track.stop()
        } finally {
            track.release()
        }
    }

    // ---- decoding: what is under the needle first, and then around it

    private val filling = Runnable { attempt(::fill) }

    private fun look() {
        handler.removeCallbacks(filling)
        handler.post(filling)
    }

    private fun fill() {
        val pcm = pcm ?: return
        val middle = Math.floorDiv(frameAt(wantedMs).toLong(), Pcm.CHUNK.toLong())
        val next = AROUND.map { middle + it }.find { !chunks.containsKey(it) } ?: return
        chunks[next] = pcm.decode(next)
        if (chunks.size > KEPT) chunks.keys.sortedByDescending { abs(it - middle) }.take(chunks.size - KEPT).forEach(chunks::remove)
        // Again, but after looking at whether the needle has moved.
        if (!closed) look()
    }

    /** Without it there is no sound while dragging, and everything else works. */
    private fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w("Scrubber", "no sound while dragging", e)
        }
    }

    private companion object {
        const val BLOCK = 192

        /** In chunks of a third of a second. Both ways, for nobody knows where the hand will go. */
        val AROUND = listOf(0L) + (1L..12L).flatMap { listOf(it, -it) }

        /** Some 20 seconds: 4 MB. */
        const val KEPT = 64
    }
}
