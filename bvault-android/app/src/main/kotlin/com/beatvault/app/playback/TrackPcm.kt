package com.beatvault.app.playback

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToLong

/**
 * A track's sound by its place, decoded where it is asked for. The same files, and the
 * same way of reading them, as the player. One thread only, but for what is [decoded].
 */
@OptIn(UnstableApi::class)
internal class TrackPcm(sources: DataSource.Factory, private val uri: Uri) : Closeable {
    private val reader = SampleReader(sources.createDataSource(), uri)
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()

    var sampleRate: Int
        private set
    private var channels: Int
    private var encoding = C.ENCODING_PCM_16BIT
    private val isMp3: Boolean
    private val encoderDelay: Int

    /**
     * The frame at which the player's times start. From an MP3 it cuts the silence of the
     * encoder when it starts from 0, and not after a jump; this is halfway, as the server
     * says it (`player_lag_ms`). That of the decoder is cut here too, by the decoder itself.
     */
    val playerStart: Int get() = if (isMp3) encoderDelay / 2 else 0

    /** Where the next decoded frame goes; negative, not known until the decoder says. */
    private var nextFrame = UNKNOWN
    private var skipBuffer = false
    private var inputEnded = false
    private var ended = false

    /** The last frame there is, once it has been seen. */
    private var lastFrame = Long.MAX_VALUE

    /** Frames in the track; [Long.MAX_VALUE] until the decoder reaches its end. */
    val end: Long get() = lastFrame

    /** Chunks being filled. */
    private val partial = HashMap<Long, ShortArray>()

    init {
        var opened: MediaCodec? = null
        try {
            val format = reader.open()
            sampleRate = format.sampleRate
            channels = format.channelCount
            isMp3 = format.sampleMimeType == MimeTypes.AUDIO_MPEG
            encoderDelay = format.encoderDelay
            if (format.pcmEncoding != Format.NO_VALUE) encoding = format.pcmEncoding
            opened = MediaCodec.createDecoderByType(checkNotNull(format.sampleMimeType))
            // With these, the decoder would cut the silence at the ends, and so move the sound.
            val whole = format.buildUpon().setEncoderDelay(0).setEncoderPadding(0).build()
            opened.configure(MediaFormatUtil.createMediaFormatFromFormat(whole), null, null, 0)
            opened.start()
            codec = opened
        } catch (e: Exception) {
            opened?.release()
            reader.close()
            throw e
        }
    }

    /**
     * The frames from [index] times [Pcm.CHUNK], counting from the first the decoder gives.
     */
    fun decode(index: Long): ShortArray {
        val from = index * Pcm.CHUNK
        if (from + Pcm.CHUNK <= 0 || from >= lastFrame) return ShortArray(2 * Pcm.CHUNK)
        val goesOn = nextFrame in (from - Pcm.CHUNK)..from || (nextFrame > from && partial.containsKey(index))
        if (!goesOn || ended) seek(from)
        partial.getOrPut(index) { ShortArray(2 * Pcm.CHUNK) }
        while (!ended && (nextFrame == UNKNOWN || nextFrame < from + Pcm.CHUNK)) step()
        return checkNotNull(partial.remove(index))
    }

    private fun seek(frame: Long) {
        partial.clear()
        codec.flush()
        // What comes first needs what was before it: an MP3 borrows from earlier frames.
        reader.seek(((frame.toDouble() / sampleRate - RUN_UP_S) * 1_000_000).toLong().coerceAtLeast(0))
        nextFrame = UNKNOWN
        skipBuffer = isMp3
        inputEnded = false
        ended = false
    }

    private fun step() {
        while (!inputEnded) {
            val input = codec.dequeueInputBuffer(0)
            if (input < 0) break
            val sample = reader.next()
            if (sample == null) {
                inputEnded = true
                codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            } else {
                checkNotNull(codec.getInputBuffer(input)).put(sample.data)
                codec.queueInputBuffer(input, 0, sample.data.size, sample.timeUs, 0)
            }
        }
        val output = codec.dequeueOutputBuffer(info, WAIT_US)
        if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(codec.outputFormat)
        if (output < 0) return
        if (info.size > 0) onSound(checkNotNull(codec.getOutputBuffer(output)), info)
        codec.releaseOutputBuffer(output, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
            ended = true
            if (nextFrame > 0) lastFrame = nextFrame
        }
    }

    private fun onFormat(format: MediaFormat) {
        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
    }

    private fun onSound(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        // After a jump, Android cuts the start of the first frame of an MP3: the next one is safe.
        if (skipBuffer) {
            skipBuffer = false
            return
        }
        // Only once: from there on they follow each other, and times are rounded.
        if (nextFrame == UNKNOWN) nextFrame = (info.presentationTimeUs * sampleRate / 1_000_000.0).roundToLong()
        data.position(info.offset).limit(info.offset + info.size)
        data.order(ByteOrder.nativeOrder())
        val frames = info.size / (bytesPerSample() * channels)
        val end = nextFrame + frames
        while (nextFrame < end) {
            val index = Math.floorDiv(nextFrame, Pcm.CHUNK.toLong())
            val at = Math.floorMod(nextFrame, Pcm.CHUNK.toLong()).toInt()
            val here = minOf(end - nextFrame, (Pcm.CHUNK - at).toLong()).toInt()
            // One that isn't seen from its start would have a hole.
            val chunk = partial[index] ?: if (at == 0) ShortArray(2 * Pcm.CHUNK).also { partial[index] = it } else null
            if (chunk == null) {
                data.position(data.position() + here * bytesPerSample() * channels)
            } else {
                for (i in at until at + here) {
                    chunk[2 * i] = data.sample()
                    chunk[2 * i + 1] = if (channels > 1) data.sample() else chunk[2 * i]
                    for (other in 2 until channels) data.sample()
                }
            }
            nextFrame += here
        }
    }

    private fun bytesPerSample() = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }

    private fun ByteBuffer.sample(): Short = when (encoding) {
        C.ENCODING_PCM_8BIT -> (((get().toInt() and 0xFF) - 128) shl 8).toShort()
        C.ENCODING_PCM_24BIT -> { get(); short }
        C.ENCODING_PCM_32BIT -> (int shr 16).toShort()
        C.ENCODING_PCM_FLOAT -> (float.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        else -> short
    }

    override fun close() {
        codec.release()
        reader.close()
    }

    private companion object {
        const val UNKNOWN = Long.MIN_VALUE
        const val RUN_UP_S = 0.15
        const val WAIT_US = 2_000L
    }
}

internal class EncodedSample(val timeUs: Long, val data: ByteArray)

/** What is inside of the file, piece by piece. */
@OptIn(UnstableApi::class)
private class SampleReader(private val source: DataSource, private val uri: Uri) : ExtractorOutput, TrackOutput, Closeable {
    private val extractor = BundledExtractorsAdapter(ExactExtractors())
    private val holder = PositionHolder()
    private var seekMap: SeekMap? = null
    private var format: Format? = null
    private var hasTrack = false
    private val samples = ArrayDeque<EncodedSample>()
    private var ended = false

    // Bytes of samples whose limits aren't known yet.
    private var bytes = ByteArray(64 * 1024)
    private var size = 0

    fun open(): Format {
        openAt(0)
        while (!ended && (format == null || seekMap == null)) read()
        return format ?: throw IOException("no sound in it")
    }

    /** Null at the end. */
    fun next(): EncodedSample? {
        while (samples.isEmpty() && !ended) read()
        return samples.removeFirstOrNull()
    }

    fun seek(timeUs: Long) {
        val position = seekMap?.takeIf { it.isSeekable }?.getSeekPoints(timeUs)?.first?.position ?: 0
        samples.clear()
        size = 0
        ended = false
        openAt(position)
        extractor.seek(position, timeUs)
    }

    private fun openAt(position: Long) {
        source.close()
        val length = source.open(DataSpec(uri, position, C.LENGTH_UNSET.toLong()))
        extractor.init(source, uri, source.responseHeaders, position, if (length == C.LENGTH_UNSET.toLong()) length else position + length, this)
    }

    private fun read() {
        when (extractor.read(holder)) {
            Extractor.RESULT_END_OF_INPUT -> ended = true
            Extractor.RESULT_SEEK -> openAt(holder.position)
        }
    }

    override fun track(id: Int, type: Int): TrackOutput {
        if (type != C.TRACK_TYPE_AUDIO || hasTrack) return DiscardingTrackOutput()
        hasTrack = true
        return this
    }

    override fun endTracks() = Unit
    override fun seekMap(seekMap: SeekMap) { this.seekMap = seekMap }
    override fun format(format: Format) { this.format = format }

    private fun room(length: Int) {
        if (size + length > bytes.size) bytes = bytes.copyOf(maxOf(2 * bytes.size, size + length))
    }

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        room(length)
        val read = input.read(bytes, size, length)
        if (read > 0) size += read
        if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw IOException("cut short")
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        room(length)
        data.readBytes(bytes, size, length)
        size += length
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        val end = this.size - offset
        samples += EncodedSample(timeUs, bytes.copyOfRange(end - size, end))
        bytes.copyInto(bytes, 0, end, this.size)
        this.size = offset
    }

    override fun close() {
        extractor.release()
        source.close()
    }
}
