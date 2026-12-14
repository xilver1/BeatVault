package com.beatvault.app.playback

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sign

/** A stretch of sound, [Pcm.CHUNK] frames of left and right, by its place in the track. */
internal fun interface Pcm {
    /** Null while it isn't decoded; outside of the track, silence. */
    fun chunk(index: Long): ShortArray?

    companion object {
        const val CHUNK = 16_384
    }
}

/**
 * A record under a needle. A hand takes it to [target], forwards or backwards, and what
 * the needle passes over is heard at the speed it passes: still, there is no sound.
 *
 * If not [exact], it is the needle that is put somewhere else, over and over, and the music
 * goes on from there: for when the hand moves over minutes at a time.
 *
 * One thread says where, and another asks for the sound.
 */
internal class Platter(
    private val sampleRate: Int,
    /** Of what it renders, which may be another: that of the phone. */
    private val outputRate: Int,
    private val pcm: Pcm,
    start: Double,
    private val exact: Boolean,
) {
    /** In frames from the start of the track. */
    @Volatile var target: Double = start

    /** The hand let go: it fades out where it is. */
    @Volatile var released: Boolean = false

    var position: Double = start
        private set

    /** Nothing to be heard any more. */
    val isSilent: Boolean get() = gain < 0.001f

    /** In frames of the track for each one that comes out. */
    private var speed = 0.0
    private var placedAt = Double.NaN
    private var gain = 0f

    private var chunkIndex = Long.MIN_VALUE
    private var chunk: ShortArray? = null

    /** Writes the next [frames] into [out], left and right. */
    fun render(out: ShortArray, frames: Int) {
        val landing: Boolean
        val next: Double
        if (exact) {
            var gap = target - position
            // Too far to run through it: lift the needle, and let it fall just before.
            if (abs(gap) > JUMP_S * sampleRate && isSilent) {
                position = target - sign(gap) * RUN_UP_S * sampleRate
                gap = target - position
                speed = sign(gap)
            }
            landing = abs(gap) > JUMP_S * sampleRate
            val seconds = frames.toDouble() / outputRate
            val wanted = (gap / (FOLLOW_S * outputRate)).coerceIn(-MAX_SPEED, MAX_SPEED)
            next = if (landing) speed else speed + (wanted - speed) * (seconds / (INERTIA_S + seconds))
        } else {
            val place = target
            if (place != placedAt && isSilent) {
                position = place
                placedAt = place
            }
            landing = place != placedAt
            next = sampleRate.toDouble() / outputRate
            speed = next
        }
        val step = (next - speed) / frames
        var heard = true
        for (i in 0 until frames) {
            speed += step
            val left = sample(position, speed, 0)
            val right = sample(position, speed, 1)
            if (left.isNaN() || right.isNaN()) heard = false
            // Almost still, a record makes no sound; a held sample would be a thump.
            val loud = if (!heard || landing || released) 0f else (abs(speed) / QUIET_SPEED).coerceAtMost(1.0).toFloat()
            gain += (loud - gain) * GAIN_STEP
            out[2 * i] = if (heard) (left * gain).toInt().toShort() else 0
            out[2 * i + 1] = if (heard) (right * gain).toInt().toShort() else 0
            // The hand doesn't wait for the sound, but the music does.
            if (heard || exact) position += speed
        }
    }

    /** Between samples, what a straight line says; when it runs, the average of what goes by. */
    private fun sample(at: Double, speed: Double, channel: Int): Float {
        val steps = ceil(abs(speed)).toInt().coerceIn(1, MAX_SPEED.toInt())
        var sum = 0f
        for (s in 0 until steps) {
            val x = at + speed * s / steps
            val frame = floor(x).toLong()
            val part = (x - frame).toFloat()
            sum += frame(frame, channel) * (1 - part) + frame(frame + 1, channel) * part
        }
        return sum / steps
    }

    private fun frame(frame: Long, channel: Int): Float {
        val index = Math.floorDiv(frame, Pcm.CHUNK.toLong())
        if (index != chunkIndex || chunk == null) {
            chunk = pcm.chunk(index)
            chunkIndex = index
        }
        val samples = chunk ?: return Float.NaN
        return samples[2 * Math.floorMod(frame, Pcm.CHUNK.toLong()).toInt() + channel].toFloat()
    }

    private companion object {
        /** How long the sound takes to catch up with the hand, smoothing the steps of the screen. */
        const val FOLLOW_S = 0.04
        const val INERTIA_S = 0.01
        const val MAX_SPEED = 16.0

        /** Farther than this is another place, as when touching the whole track. */
        const val JUMP_S = 1.5
        const val RUN_UP_S = 0.25

        /** Of normal speed. */
        const val QUIET_SPEED = 0.04

        /** About two milliseconds to go up or down. */
        const val GAIN_STEP = 0.012f
    }
}
