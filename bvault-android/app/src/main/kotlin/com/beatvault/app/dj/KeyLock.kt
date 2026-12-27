package com.beatvault.app.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Key lock (rekordbox's Master Tempo): the track faster or slower, at its own pitch. WSOLA, the
 * way SoundTouch does it: the sound is taken in pieces of some 30 ms that overlap by half, read
 * at the track's own pitch from where the deck is, and each piece is placed, within a few
 * milliseconds, where it best continues the one before; then they are faded into each other.
 * The deck's position goes on as without it, so sync, loops and cues don't notice.
 *
 * Audio thread only, and nothing is created while it runs.
 */
class KeyLock(outRate: Int) {
    /** Frames between pieces, at the output's rate; a piece is two of them. */
    private val hop = (outRate * HOP_S).toInt()
    private val size = 2 * hop

    /** How far either way a piece may go to fit. */
    private val reach = (outRate * REACH_S).toInt()

    /** Hann's, so that two halves overlapping add up to one. */
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }

    private val headL = FloatArray(hop)
    private val headR = FloatArray(hop)
    private val tailL = FloatArray(hop)
    private val tailR = FloatArray(hop)
    private var index = hop
    private var lastStart = Double.NaN

    // For the search, in mono and one frame in [STEP].
    private val wanted = FloatArray(hop / STEP)
    private val around = FloatArray((2 * reach + hop) / STEP + 1)

    /** The frame [next] made. */
    var outL = 0f
        private set
    var outR = 0f
        private set

    /** Starts afresh: after a scratch, a stop, or with the key lock just turned on. */
    fun reset() {
        lastStart = Double.NaN
        tailL.fill(0f)
        tailR.fill(0f)
        index = hop
    }

    /**
     * One frame of [samples], the deck being at [position] (frames of the track) and [base]
     * frames of the track making one of the output at its own pitch.
     */
    fun next(samples: Samples, position: Double, base: Double) {
        if (index == hop) piece(samples, position, base)
        outL = headL[index]
        outR = headR[index]
        index++
    }

    private fun piece(samples: Samples, position: Double, base: Double) {
        // Where the last piece would go on, and so where this one is best like it.
        val natural = lastStart + hop * base
        val start = if (!lastStart.isNaN() && abs(position - natural) < size * base) {
            position + bestShift(samples, position, natural, base) * base
        } else {
            // A jump, a loop going round, or the first: no fitting, the fade does it.
            position
        }
        for (j in 0 until hop) {
            val at = start + j * base
            val w = window[j]
            headL[j] = tailL[j] + w * read(samples, at, 0)
            headR[j] = tailR[j] + w * read(samples, at, 1)
        }
        for (j in 0 until hop) {
            val at = start + (j + hop) * base
            val w = window[j + hop]
            tailL[j] = w * read(samples, at, 0)
            tailR[j] = w * read(samples, at, 1)
        }
        lastStart = start
        index = 0
    }

    /**
     * Output frames to move a piece starting at [position] so that it sounds most like the
     * last one going on from [natural]: coarse first, a frame in [STEP], then frame by frame.
     */
    private fun bestShift(samples: Samples, position: Double, natural: Double, base: Double): Int {
        for (i in wanted.indices) wanted[i] = mono(samples, natural + i * STEP * base)
        val from = position - reach * base
        for (i in around.indices) around[i] = mono(samples, from + i * STEP * base)
        var best = 0
        var bestScore = Double.NEGATIVE_INFINITY
        var shift = -reach
        while (shift <= reach) {
            val offset = (shift + reach) / STEP
            var dot = 0.0
            var energy = 1e-9
            for (i in wanted.indices) {
                val c = around[offset + i]
                dot += c * wanted[i]
                energy += c * c
            }
            val score = dot / sqrt(energy)
            if (score > bestScore) {
                bestScore = score
                best = shift
            }
            shift += STEP
        }
        // Around the best, frame by frame.
        var fine = best
        var fineScore = Double.NEGATIVE_INFINITY
        for (s in (best - STEP + 1) until (best + STEP)) {
            if (s < -reach || s > reach) continue
            var dot = 0.0
            var energy = 1e-9
            for (i in wanted.indices) {
                val c = mono(samples, position + (s + i * STEP) * base)
                dot += c * wanted[i]
                energy += c * c
            }
            val score = dot / sqrt(energy)
            if (score > fineScore) {
                fineScore = score
                fine = s
            }
        }
        return fine
    }

    private fun mono(samples: Samples, at: Double): Float = read(samples, at, 0) + read(samples, at, 1)

    /** Between two frames, the straight line; silence where it isn't decoded yet. */
    private fun read(samples: Samples, at: Double, side: Int): Float {
        if (at < 0) return 0f
        val frame = floor(at).toLong()
        val part = (at - frame).toFloat()
        val a = samples.at(frame, side).let { if (it.isNaN()) 0f else it }
        if (part == 0f) return a
        val b = samples.at(frame + 1, side).let { if (it.isNaN()) 0f else it }
        return a * (1 - part) + b * part
    }

    companion object {
        const val HOP_S = 0.015
        const val REACH_S = 0.0075

        /** The coarse search looks at one frame in this many. */
        private const val STEP = 4
    }
}
