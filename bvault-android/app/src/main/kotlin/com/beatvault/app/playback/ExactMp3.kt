package com.beatvault.app.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.mp3.Mp3Extractor

/**
 * Extractors with which the time after a jump is the real one, as cue points need.
 *
 * In an MP3 of variable bit rate, the player jumps by a table in its header that can be
 * off by a second, and believes to be where it was asked to. Without the table it
 * builds an exact one as it reads; jumping ahead then means reading what is in between.
 * In one of constant bit rate it can be off by some hundredths; see [removeMisleading].
 */
@OptIn(UnstableApi::class)
internal class ExactExtractors : ExtractorsFactory {
    // Lets files without an index be seeked too.
    private val usual = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
        .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)

    override fun createExtractors(): Array<Extractor> = usual.createExtractors().exact()
    override fun createExtractors(uri: Uri, headers: Map<String, List<String>>): Array<Extractor> =
        usual.createExtractors(uri, headers).exact()

    private fun Array<Extractor>.exact(): Array<Extractor> =
        map { if (it is Mp3Extractor) ExactMp3(it) else it }.toTypedArray()
}

@OptIn(UnstableApi::class)
private class ExactMp3(private val real: Extractor) : Extractor by real {
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = real.read(WithoutTable(input), seekPosition)
}

/** What is read from [input], without what leads to wrong times. */
@OptIn(UnstableApi::class)
private class WithoutTable(private val input: ExtractorInput) : ExtractorInput by input {
    override fun peekFully(target: ByteArray, offset: Int, length: Int) {
        input.peekFully(target, offset, length)
        removeMisleading(target, offset, offset + length)
    }
}

private const val HAS_FRAMES = 1
private const val HAS_BYTES = 2
private const val HAS_TABLE = 4
private const val TABLE_SIZE = 100

/**
 * The header is its name, flags, and then the fields these announce: how many frames, how
 * many bytes, the table and the quality. Of a `Xing` one, the table goes. Of an `Info` one,
 * the frames: the player would work out the bit rate with them, a little off, when the
 * frames themselves say it.
 */
internal fun removeMisleading(frame: ByteArray, from: Int, to: Int) {
    // Where it is depends on the format: after the frame's header and side information.
    for (at in from..minOf(from + 36, to - 8)) {
        val flags = frame[at + 7].toInt()
        when (String(frame, at, 4, Charsets.ISO_8859_1)) {
            "Xing" -> return remove(frame, at, HAS_TABLE, at + 8 + 4 * (flags and (HAS_FRAMES or HAS_BYTES)).countOneBits(), TABLE_SIZE, to)
            "Info" -> return remove(frame, at, HAS_FRAMES, at + 8, 4, to)
        }
    }
}

private fun remove(frame: ByteArray, header: Int, flag: Int, field: Int, size: Int, to: Int) {
    val flags = frame[header + 7].toInt()
    if (flags and flag == 0 || field + size > to) return
    frame.copyInto(frame, field, field + size, to)
    frame.fill(0, to - size, to)
    frame[header + 7] = (flags and flag.inv()).toByte()
}
