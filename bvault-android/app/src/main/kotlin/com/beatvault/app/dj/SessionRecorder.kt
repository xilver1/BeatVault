package com.beatvault.app.dj

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.beatvault.app.lab.LabLog
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

/**
 * Frames from the audio thread to another, without a lock or anything created: the audio
 * thread can't wait for a disk. If the other falls behind and it fills, frames are dropped
 * and counted rather than the sound breaking.
 */
class FrameRing(capacityFrames: Int) {
    private val size = Integer.highestOneBit((2 * capacityFrames - 1).coerceAtLeast(1)) shl 1
    private val mask = (size - 1).toLong()
    private val data = FloatArray(size)
    private val written = AtomicLong()
    private val read = AtomicLong()

    /** Frames that didn't fit. */
    @Volatile var dropped = 0L
        private set

    /** The audio thread's: [frames] frames of left and right from [from]. */
    fun write(from: FloatArray, frames: Int) {
        val n = 2 * frames
        val w = written.get()
        if (size - (w - read.get()) < n) {
            dropped += frames
            return
        }
        for (i in 0 until n) data[((w + i) and mask).toInt()] = from[i]
        written.lazySet(w + n)
    }

    /** The other thread's: as many values as there are, up to [into]'s size. Whole frames. */
    fun read(into: FloatArray): Int {
        val r = read.get()
        val n = (minOf(into.size.toLong(), written.get() - r).toInt()) and 1.inv()
        for (i in 0 until n) into[i] = data[((r + i) and mask).toInt()]
        read.lazySet(r + n)
        return n
    }
}

/** −1..1 as 16-bit samples, little-endian, as the encoder takes them. */
internal fun toPcm16(from: FloatArray, count: Int, into: ByteArray) {
    for (i in 0 until count) {
        val s = (from[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
        into[2 * i] = s.toByte()
        into[2 * i + 1] = (s shr 8).toByte()
    }
}

/**
 * The session's master, as the speaker hears it, to an AAC file in Music/BeatVault. The audio
 * thread puts its frames in [ring] while it is there; a thread of its own encodes and writes.
 */
class SessionRecorder(private val context: Context, private val rate: Int, private val log: LabLog) {
    /** A session kept: its file's name, and how long it is. */
    data class Saved(val name: String, val seconds: Double)

    /** Non-null while recording: the audio thread writes the master into it. */
    @Volatile var ring: FrameRing? = null
        private set

    @Volatile private var running = false
    private var thread: Thread? = null
    private var result: Saved? = null

    val recording: Boolean get() = ring != null

    /** Starts; false if the file or the encoder can't be had. */
    fun start(): Boolean {
        if (ring != null) return true
        val name = "BeatVault " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm")) + ".m4a"
        val target = runCatching { open(name) }.getOrElse {
            log.add("pinchar", "grabar: no se pudo crear el fichero: $it")
            return false
        }
        val codec = runCatching { encoder() }.getOrElse {
            log.add("pinchar", "grabar: no hay codificador AAC: $it")
            target.discard()
            return false
        }
        val ring = FrameRing(rate * RING_SECONDS)
        running = true
        result = null
        thread = Thread({ result = encode(codec, target, ring, name) }, "bv-dj-record").also { it.start() }
        this.ring = ring
        log.add("pinchar", "grabando en $name")
        return true
    }

    /** Stops and finishes the file; null if nothing could be kept. Waits for the writer. */
    fun stop(): Saved? {
        val ring = ring ?: return null
        this.ring = null
        running = false
        thread?.join(STOP_WAIT_MS)
        thread = null
        if (ring.dropped > 0) log.add("pinchar", "grabar: ${ring.dropped} frames perdidos")
        return result
    }

    private fun encoder(): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 2)
        }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
    }

    private fun encode(codec: MediaCodec, target: Target, ring: FrameRing, name: String): Saved? {
        val floats = FloatArray(CHUNK)
        val bytes = ByteArray(CHUNK * 2)
        val info = MediaCodec.BufferInfo()
        var muxer: MediaMuxer? = null
        var track = -1
        var frames = 0L
        var samplesOut = 0
        var ended = false
        var endQueued = false
        try {
            val mux = target.muxer()
            muxer = mux
            // Out: what the encoder has made, to the file.
            fun drain() {
                while (true) {
                    val output = codec.dequeueOutputBuffer(info, 0)
                    if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                        continue
                    }
                    if (output < 0) return
                    val config = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!config && info.size > 0 && track >= 0) {
                        mux.writeSampleData(track, codec.getOutputBuffer(output)!!, info)
                        samplesOut++
                    }
                    codec.releaseOutputBuffer(output, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        ended = true
                        return
                    }
                }
            }
            while (!ended) {
                // In: what the audio thread left; once it has stopped and all is in, the end.
                if (!endQueued) {
                    val n = ring.read(floats)
                    if (n > 0 || !running) {
                        var input: Int
                        do {
                            input = codec.dequeueInputBuffer(WAIT_US)
                            if (input < 0) drain()
                        } while (input < 0)
                        val time = frames * 1_000_000 / rate
                        if (n > 0) {
                            toPcm16(floats, n, bytes)
                            codec.getInputBuffer(input)!!.apply { clear(); put(bytes, 0, 2 * n) }
                            codec.queueInputBuffer(input, 0, 2 * n, time, 0)
                            frames += n / 2
                        } else {
                            codec.queueInputBuffer(input, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            endQueued = true
                        }
                    } else {
                        Thread.sleep(IDLE_MS)
                    }
                } else {
                    Thread.sleep(IDLE_MS)
                }
                drain()
            }
            if (samplesOut == 0) {
                target.discard()
                return null
            }
            mux.stop()
            mux.release()
            muxer = null
            target.keep()
            val seconds = frames.toDouble() / rate
            log.add("pinchar", "grabación guardada: $name, ${"%.0f".format(seconds)} s")
            return Saved(name, seconds)
        } catch (e: Exception) {
            log.add("pinchar", "grabar: error $e")
            runCatching { muxer?.release() }
            target.discard()
            return null
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    /** Where the file goes: Music/BeatVault, seen by any app, or the app's own music folder before Android 10. */
    private interface Target {
        fun muxer(): MediaMuxer
        fun keep()
        fun discard()
    }

    private fun open(name: String): Target {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri: Uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore no dio sitio")
            return object : Target {
                private var fd: ParcelFileDescriptor? = null
                override fun muxer(): MediaMuxer {
                    val fd = resolver.openFileDescriptor(uri, "rw") ?: error("no se pudo abrir $uri")
                    this.fd = fd
                    return MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                }
                override fun keep() {
                    fd?.close()
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                }
                override fun discard() {
                    runCatching { fd?.close() }
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), FOLDER).apply { mkdirs() }
        val file = File(dir, name)
        return object : Target {
            override fun muxer() = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            override fun keep() = Unit
            override fun discard() { file.delete() }
        }
    }

    companion object {
        const val FOLDER = "BeatVault"
        private const val BIT_RATE = 256_000
        private const val RING_SECONDS = 4
        private const val CHUNK = 4096
        private const val WAIT_US = 10_000L
        private const val IDLE_MS = 5L
        private const val STOP_WAIT_MS = 5_000L
    }
}
