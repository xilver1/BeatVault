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

/** What is read from [input], but for the table of the `Xing` header, if there is one. */
@OptIn(UnstableApi::class)
private class WithoutTable(private val input: ExtractorInput) : ExtractorInput by input {
    override fun peekFully(target: ByteArray, offset: Int, length: Int) {
        input.peekFully(target, offset, length)
        removeTable(target, offset, offset + length)
    }
}

private const val HAS_TABLE = 4
private const val TABLE_SIZE = 100

/** `Xing`, flags, and then the fields these announce: frames, bytes, table and quality. */
internal fun removeTable(frame: ByteArray, from: Int, to: Int) {
    // Where it is depends on the format: after the frame's header and side information.
    val at = (from..minOf(from + 36, to - 8)).find { String(frame, it, 4, Charsets.ISO_8859_1) == "Xing" } ?: return
    val flags = frame[at + 7].toInt()
    if (flags and HAS_TABLE == 0) return
    val table = at + 8 + 4 * (flags and 3).countOneBits()
    if (table + TABLE_SIZE > to) return
    frame.copyInto(frame, table, table + TABLE_SIZE, to)
    frame.fill(0, to - TABLE_SIZE, to)
    frame[at + 7] = (flags and HAS_TABLE.inv()).toByte()
}
