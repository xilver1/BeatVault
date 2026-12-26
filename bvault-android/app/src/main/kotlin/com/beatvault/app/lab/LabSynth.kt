package com.beatvault.app.lab

import kotlin.math.PI
import kotlin.math.sin

/** What the laboratory plays between clicks. */
enum class Tone { Silence, Left, Right, Both }

/**
 * The test sounds, written into interleaved stereo floats: a steady 1 kHz tone on one side or
 * both (which side of the split cable is which, and whether the sound ever breaks), and a click
 * with a sharp start on both sides, easy to find in a recording.
 */
class LabSynth(private val rate: Int) {
    @Volatile var tone = Tone.Silence
    private var phase = 0.0
    private var clickLeft = 0

    /** The click starts with the next frame written. */
    fun click() { clickLeft = clickFrames }

    val clickFrames = rate * CLICK_MS / 1000

    fun fill(out: FloatArray, frames: Int) {
        val step = 2 * PI * TONE_HZ / rate
        val tone = tone
        for (f in 0 until frames) {
            var left = 0f
            var right = 0f
            if (tone != Tone.Silence) {
                val s = (TONE_LEVEL * sin(phase)).toFloat()
                if (tone != Tone.Right) left = s
                if (tone != Tone.Left) right = s
                phase += step
                if (phase > 2 * PI) phase -= 2 * PI
            }
            if (clickLeft > 0) {
                // A square wave of 3 kHz: full strength from its first sample.
                val i = clickFrames - clickLeft
                val c = if ((i * 2 * CLICK_HZ / rate) % 2 == 0) CLICK_LEVEL else -CLICK_LEVEL
                left += c
                right += c
                clickLeft--
            }
            out[2 * f] = left
            out[2 * f + 1] = right
        }
    }

    companion object {
        const val TONE_HZ = 1_000.0
        /** −12 dBFS: loud enough to measure, far from clipping when a click is added. */
        const val TONE_LEVEL = 0.25
        const val CLICK_MS = 4
        const val CLICK_HZ = 3_000
        const val CLICK_LEVEL = 0.7f
    }
}

/**
 * When the frame [frame] will leave the phone, from Android's latest report that frame
 * [stampFrame] left at [stampNanos]. Both on the [System.nanoTime] clock.
 */
fun heardAt(frame: Long, stampFrame: Long, stampNanos: Long, rate: Int): Long =
    stampNanos + (frame - stampFrame) * 1_000_000_000L / rate

/** Smallest, mean and largest of the latencies measured, in milliseconds. */
data class Spread(val count: Int, val min: Double, val mean: Double, val max: Double) {
    companion object {
        fun of(values: List<Double>) =
            if (values.isEmpty()) null else Spread(values.size, values.min(), values.average(), values.max())
    }
}
