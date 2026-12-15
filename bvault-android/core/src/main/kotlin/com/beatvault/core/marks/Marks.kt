package com.beatvault.core.marks

import com.beatvault.core.network.CueDto
import com.beatvault.core.network.GridDto
import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** What the user put on top of a track's analysis. */
@Serializable
data class Marks(
    /** Null is the analysis' own. */
    val grid: Grid? = null,
    val cues: List<Cue> = emptyList(),
) {
    fun cue(slot: Int): Cue? = cues.find { it.slot == slot }

    /** [cue] in its slot, instead of the one that was there. */
    fun with(cue: Cue) = copy(cues = (without(cue.slot).cues + cue).sortedBy { it.slot })
    fun without(slot: Int) = copy(cues = cues.filterNot { it.slot == slot })
}

/**
 * Beats at a constant tempo, in both directions from [downbeatMs], where some bar of
 * four starts. Times are rekordbox's, which aren't quite the player's: see
 * [TrackMarks.playerLagMs].
 */
@Serializable
data class Grid(val bpm: Double, val downbeatMs: Double) {
    val beatMs: Double get() = 60_000 / bpm

    /** Beats from the downbeat to [timeMs], negative before it. */
    fun beatAt(timeMs: Double): Double = (timeMs - downbeatMs) / beatMs
    fun timeOf(beat: Long): Double = downbeatMs + beat * beatMs

    /** The beat closest to [timeMs], or the next one if that is before the track starts. */
    fun nearestBeatMs(timeMs: Double): Double {
        val nearest = timeOf(beatAt(timeMs).roundToLong())
        return if (nearest < 0) nearest + beatMs else nearest
    }

    /**
     * The tempo with which a bar starts at [timeMs] too, and the downbeat stays where it is.
     * The farther they are, the more exact. Next to the downbeat it is that one that moves.
     */
    fun withDownbeatAlsoAt(timeMs: Double): Grid {
        val bars = (beatAt(timeMs) / BAR).roundToLong()
        if (bars == 0L) return copy(downbeatMs = timeMs)
        // Finer than what is shown: a hundredth of a BPM is some 30 ms after six minutes.
        val tempo = (60_000.0 * BAR * bars / (timeMs - downbeatMs) * 10_000).roundToLong() / 10_000.0
        return if (tempo in BPM_RANGE) copy(bpm = tempo) else this
    }

    /** Bar and beat at [timeMs], as rekordbox counts them: the first whole bar is the 1. */
    fun place(timeMs: Double): Pair<Long, Int> {
        val first = ceil(beatAt(0.0) / BAR).toLong()
        // The player only knows of whole milliseconds: just before the beat is the beat.
        val beat = floor(beatAt(timeMs + 2)).toLong()
        return Math.floorDiv(beat, BAR.toLong()) - first + 1 to Math.floorMod(beat, BAR.toLong()).toInt() + 1
    }

    companion object {
        const val BAR = 4
        val BPM_RANGE = 20.0..500.0
    }
}

/** A hot cue. [slot] goes from 1 to 8, which players call A to H. */
@Serializable
data class Cue(
    val slot: Int,
    val timeMs: Double,
    /** One of [CueColors], or 0. */
    val color: Int = 0,
    val name: String = "",
) {
    val letter: Char get() = letterOf(slot)

    companion object {
        const val SLOTS = 8
        const val MAX_NAME = 64
        fun letterOf(slot: Int): Char = 'A' + slot - 1
    }
}

/** The colours rekordbox has for hot cues, in its order: its code for each, and the colour. */
val CueColors: Map<Int, Int> = linkedMapOf(
    0x31 to 0xDE44CF, 0x38 to 0xB432FF, 0x3C to 0xAA72FF, 0x3E to 0x6473FF,
    0x01 to 0x305AFF, 0x05 to 0x50B4FF, 0x09 to 0x00E0FF, 0x0E to 0x1FA392,
    0x12 to 0x10B176, 0x16 to 0x28E214, 0x1A to 0xA5E116, 0x1E to 0xB4BE04,
    0x20 to 0xC3AF04, 0x26 to 0xE0641B, 0x2A to 0xE62828, 0x2D to 0xFF127B,
)

data class TrackMarks(
    val marks: Marks = Marks(),
    /** The analysis' grid; null if it isn't analyzed. */
    val analyzed: Grid? = null,
    /** To add to where the player is for the time marks are in. */
    val playerLagMs: Double = 0.0,
) {
    val grid: Grid? get() = marks.grid ?: analyzed
}

/**
 * What both phones want, when each changed the marks without knowing about the other:
 * [mine], with what only [theirs] touched since [base].
 */
internal fun merge(base: Marks, mine: Marks, theirs: Marks) = Marks(
    grid = if (mine.grid != base.grid) mine.grid else theirs.grid,
    cues = (1..Cue.SLOTS).mapNotNull { slot ->
        (if (mine.cue(slot) != base.cue(slot)) mine else theirs).cue(slot)
    },
)

internal fun GridDto.toModel() = Grid(bpm, downbeatMs)
internal fun Grid.toDto() = GridDto(bpm, downbeatMs)
internal fun CueDto.toModel() = Cue(slot, timeMs, color, name)
internal fun Cue.toDto() = CueDto(slot, timeMs, color, name)
