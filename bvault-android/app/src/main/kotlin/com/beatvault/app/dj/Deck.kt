package com.beatvault.app.dj

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.floor

/** A track's sound, frame by frame. Read by the audio thread only. */
interface Samples {
    val rate: Int

    /** In frames; [Long.MAX_VALUE] while it isn't known yet. */
    val length: Long

    /** One side of one frame; silence outside the track, NaN where it isn't decoded yet. */
    fun at(frame: Long, side: Int): Float
}

/**
 * One deck, as on a CDJ: play, cue, tempo, a platter to scratch and nudge, and jumps. The
 * control thread sends orders and sets values; the audio thread renders it block by block.
 * Positions are in frames of the track.
 */
class Deck(private val outRate: Int) {
    sealed interface Order {
        class Load(val samples: Samples, val startFrame: Double) : Order
        data object Unload : Order
        data object Play : Order
        data object CueDown : Order
        data object CueUp : Order
        class Jump(val frame: Double, val play: Boolean) : Order
    }

    private val orders = ConcurrentLinkedQueue<Order>()
    fun send(order: Order) { orders += order }

    /** −1..+1 of the tempo range, set by the fader or by sync. */
    @Volatile var tempo = 0.0

    /** The top of the platter is held: it moves the record. */
    @Volatile var touched = false
    private val scratchTicks = AtomicInteger()
    private val nudgeTicks = AtomicInteger()

    /** Frames still to catch up, ahead (positive) or behind, to bring the beats in line. */
    @Volatile var phaseToCatch = 0.0

    /** Steps of the platter in a whole turn, which sets how far a scratch goes. */
    @Volatile var ticksPerRev = TICKS_PER_REV

    fun scratch(ticks: Int) { scratchTicks.addAndGet(ticks) }
    fun nudge(ticks: Int) { nudgeTicks.addAndGet(ticks) }

    // ---- what the others see, written once a block

    @Volatile var shownPosition = 0.0
        private set
    @Volatile var shownSpeed = 0.0
        private set
    @Volatile var shownPlaying = false
        private set
    @Volatile var shownCue = 0.0
        private set
    @Volatile var loaded: Samples? = null
        private set

    /** Paused on the cue point: the Cue button lights up. */
    val atCue: Boolean get() = !shownPlaying && abs(shownPosition - shownCue) < (loaded?.rate ?: outRate) * AT_CUE_S

    // ---- the audio thread's own

    private var samples: Samples? = null
    private var position = 0.0
    private var playing = false
    private var previewing = false
    private var cue = 0.0
    private var speed = 0.0
    private var bend = 0.0
    private var fade = 1f

    /** Adds this deck's sound to nothing: writes [frames] frames of left and right into [out]. */
    fun render(out: FloatArray, frames: Int) {
        while (true) apply(orders.poll() ?: break)
        val samples = samples
        if (samples == null) {
            out.fill(0f, 0, 2 * frames)
            publish()
            return
        }
        val base = samples.rate.toDouble() / outRate
        val seconds = frames.toDouble() / outRate
        val scratched = scratchTicks.getAndSet(0)
        val nudged = nudgeTicks.getAndSet(0)
        val target = if (touched) {
            // The record goes where the hand takes it, at the speed of the hand.
            base * scratched / ticksPerRev / seconds / REVS_PER_S
        } else {
            bend = (bend + nudged * NUDGE_PER_TICK).coerceIn(-MAX_BEND, MAX_BEND)
            if (playing) base * (1 + tempo * TEMPO_RANGE) * (1 + bend) else 0.0
        }
        bend *= BEND_DECAY
        // A hand stops a record at once; a motor needs a moment, but a short one.
        val follow = if (touched) SCRATCH_FOLLOW else MOTOR_FOLLOW
        val next = speed + (target - speed) * (seconds / (follow + seconds))
        val step = (next - speed) / frames
        // Sync's correction: a little faster or slower until the beats meet.
        val catch = phaseToCatch
        val perFrame = if (playing && !touched && catch != 0.0) {
            (catch / (CATCH_S * outRate)).coerceIn(-MAX_CATCH * base, MAX_CATCH * base)
        } else {
            0.0
        }
        if (perFrame != 0.0) phaseToCatch = catch - perFrame * frames
        val end = samples.length
        for (i in 0 until frames) {
            speed += step
            val left = sample(samples, position, 0)
            val right = sample(samples, position, 1)
            if (fade < 1f) fade = (fade + FADE_STEP).coerceAtMost(1f)
            out[2 * i] = if (left.isNaN()) 0f else left * fade
            out[2 * i + 1] = if (right.isNaN()) 0f else right * fade
            // Not decoded yet: the music waits for it, unless a hand is moving it.
            if (!left.isNaN() || touched) position += speed + perFrame
            if (position < 0) position = 0.0
            if (position >= end) {
                position = end.toDouble()
                playing = false
            }
        }
        publish()
    }

    private fun apply(order: Order) {
        when (order) {
            is Order.Load -> {
                samples = order.samples
                position = order.startFrame
                cue = order.startFrame
                playing = false
                previewing = false
                speed = 0.0
                bend = 0.0
                phaseToCatch = 0.0
                loaded = order.samples
            }
            Order.Unload -> {
                samples = null
                playing = false
                loaded = null
            }
            Order.Play -> if (previewing) previewing = false else playing = !playing
            Order.CueDown -> when {
                // Back to the cue, and wait there.
                playing && !previewing -> jump(cue, play = false)
                !playing && abs(position - cue) < rateOf() * AT_CUE_S -> {
                    previewing = true
                    playing = true
                }
                !playing -> cue = position
            }
            Order.CueUp -> if (previewing) {
                previewing = false
                jump(cue, play = false)
            }
            is Order.Jump -> jump(order.frame, order.play)
        }
    }

    private fun jump(frame: Double, play: Boolean) {
        if (frame != position) fade = 0f
        position = frame.coerceAtLeast(0.0)
        playing = play
        previewing = false
        phaseToCatch = 0.0
        if (!play) speed = 0.0
    }

    private fun rateOf() = samples?.rate ?: outRate

    private fun publish() {
        shownPosition = position
        shownSpeed = speed
        shownPlaying = playing
        shownCue = cue
    }

    /** Between two frames, the straight line between them. */
    private fun sample(samples: Samples, at: Double, side: Int): Float {
        val frame = floor(at).toLong()
        val part = (at - frame).toFloat()
        val a = samples.at(frame, side)
        if (part == 0f) return a
        return a * (1 - part) + samples.at(frame + 1, side) * part
    }

    companion object {
        /** ±8 %, as most players start. */
        const val TEMPO_RANGE = 0.08

        /**
         * Platter steps in one turn. Estimated from E4 (2026-12-26), to be measured with a
         * whole turn: Mixxx says 128, which the speed of the messages seen rules out.
         */
        const val TICKS_PER_REV = 720.0

        /** A record at 33⅓ rpm. */
        const val REVS_PER_S = (33.0 + 1.0 / 3.0) / 60.0

        const val NUDGE_PER_TICK = 0.004
        const val MAX_BEND = 0.12
        const val BEND_DECAY = 0.85

        const val SCRATCH_FOLLOW = 0.004
        const val MOTOR_FOLLOW = 0.01

        /** How long sync takes to bring the beats together, and how much faster it may go. */
        const val CATCH_S = 0.4
        const val MAX_CATCH = 0.05

        const val AT_CUE_S = 0.02

        /** Some two milliseconds to come back after a jump. */
        const val FADE_STEP = 1f / 96
    }
}
