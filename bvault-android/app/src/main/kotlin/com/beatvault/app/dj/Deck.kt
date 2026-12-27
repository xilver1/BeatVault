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
 * One deck, as on a CDJ: play, cue, tempo, a platter to scratch and nudge, jumps, loops, and
 * the two effects that are the deck's own, roll and brake. The control thread sends orders
 * and sets values; the audio thread renders it block by block. Positions are in frames of
 * the track.
 */
class Deck(private val outRate: Int) {
    sealed interface Order {
        class Load(val samples: Samples, val startFrame: Double) : Order
        data object Unload : Order
        data object Play : Order
        data object CueDown : Order
        data object CueUp : Order

        /** Somewhere else; a loop the deck leaves behind is left. */
        class Jump(val frame: Double, val play: Boolean) : Order

        /** The same, but when the deck gets to [at]: rekordbox's quantize, on the next beat. */
        class JumpAt(val at: Double, val to: Double) : Order

        /** Some beats on or back, and the loop with it: beat jump. */
        class Move(val frames: Double) : Order

        /** Plays from [start] to [end] over and over; a new one while looping resizes it. */
        class Loop(val start: Double, val end: Double) : Order
        data object LoopOff : Order

        /** A loop while it is held, with the track going on beneath: let go, it is where it would be. */
        class Roll(val start: Double, val end: Double) : Order
        data object RollOff : Order

        /** The motor stops as a turntable's, while held; then the track goes on from where it would be. */
        class Brake(val on: Boolean) : Order
    }

    private val orders = ConcurrentLinkedQueue<Order>()
    fun send(order: Order) { orders += order }

    /** How much faster than the record, +0.05 for 5 %: set by the fader or by sync. */
    @Volatile var pitch = 0.0

    /** The screen's pitch bend, held: a little faster or slower until it is let go. */
    @Volatile var held = 0.0

    /** The top of the platter is held: it moves the record. */
    @Volatile var touched = false
    private val scratchTicks = AtomicInteger()
    private val nudgeTicks = AtomicInteger()

    /** Frames still to catch up, ahead (positive) or behind, to bring the beats in line. */
    @Volatile var phaseToCatch = 0.0

    /** Key lock: faster or slower, at the track's own pitch. Not while scratching or braking. */
    @Volatile var keyLock = false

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

    /** The loop that plays, a roll's while there is one; NaN when there is none. */
    @Volatile var shownLoopStart = Double.NaN
        private set
    @Volatile var shownLoopEnd = Double.NaN
        private set
    @Volatile var shownRolling = false
        private set
    @Volatile var shownBraking = false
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
    private val lock = KeyLock(outRate)
    private var locked = false

    private var loopStart = Double.NaN
    private var loopEnd = Double.NaN
    private var rollStart = Double.NaN
    private var rollEnd = Double.NaN
    private var braking = false

    /** Where the track would be without the roll or the brake. */
    private var slip = 0.0
    private var pendingAt = Double.NaN
    private var pendingTo = 0.0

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
        bend = (bend + nudged * NUDGE_PER_TICK).coerceIn(-MAX_BEND, MAX_BEND)
        val motor = if (playing) base * (1 + pitch) * (1 + bend + held) else 0.0
        val target = when {
            // The record goes where the hand takes it, at the speed of the hand.
            touched -> base * scratched / ticksPerRev / seconds / REVS_PER_S
            braking -> 0.0
            else -> motor
        }
        bend *= BEND_DECAY
        // A hand stops a record at once; a motor needs a moment, but a short one; a brake, longer.
        val follow = when {
            touched -> SCRATCH_FOLLOW
            braking -> BRAKE_FOLLOW
            else -> MOTOR_FOLLOW
        }
        val next = speed + (target - speed) * (seconds / (follow + seconds))
        val step = (next - speed) / frames
        // Sync's correction: a little faster or slower until the beats meet.
        val catch = phaseToCatch
        val perFrame = if (playing && !touched && !braking && catch != 0.0) {
            (catch / (CATCH_S * outRate)).coerceIn(-MAX_CATCH * base, MAX_CATCH * base)
        } else {
            0.0
        }
        if (perFrame != 0.0) phaseToCatch = catch - perFrame * frames
        val slipping = !rollStart.isNaN() || braking
        val end = samples.length
        // Key lock only at a motor's speed: a hand, a brake or a start are a record's.
        val stretching = keyLock && playing && !touched && !braking && speed > base * MIN_LOCKED_SPEED
        if (stretching != locked) {
            // From one to the other there is a jump of a few milliseconds: faded, not heard.
            if (stretching) lock.reset()
            fade = 0f
            locked = stretching
        }
        for (i in 0 until frames) {
            speed += step
            val left: Float
            val right: Float
            if (stretching) {
                if (samples.at(position.toLong(), 0).isNaN()) {
                    left = Float.NaN
                    right = Float.NaN
                } else {
                    lock.next(samples, position, base)
                    left = lock.outL
                    right = lock.outR
                }
            } else {
                left = sample(samples, position, 0)
                right = sample(samples, position, 1)
            }
            if (fade < 1f) fade = (fade + FADE_STEP).coerceAtMost(1f)
            out[2 * i] = if (left.isNaN()) 0f else left * fade
            out[2 * i + 1] = if (right.isNaN()) 0f else right * fade
            // Not decoded yet: the music waits for it, unless a hand is moving it.
            val moving = !left.isNaN() || touched
            if (moving) position += speed + perFrame
            if (slipping && moving) slip += motor
            if (position < 0) position = 0.0
            wrap()
            if (!pendingAt.isNaN() && position >= pendingAt) {
                val to = pendingTo
                pendingAt = Double.NaN
                jump(to, playing)
            }
            if (position >= end) {
                position = end.toDouble()
                playing = false
            }
        }
        publish()
    }

    /** Back to a loop's start when its end is reached, going forward: a roll's first. */
    private fun wrap() {
        val rolling = !rollStart.isNaN()
        val start = if (rolling) rollStart else loopStart
        if (start.isNaN()) return
        val end = if (rolling) rollEnd else loopEnd
        if (position >= end && speed > 0) position = start + (position - end) % (end - start)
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
                clearLoops()
            }
            Order.Unload -> {
                samples = null
                playing = false
                loaded = null
                clearLoops()
            }
            Order.Play -> {
                pendingAt = Double.NaN
                if (previewing) previewing = false else playing = !playing
                if (!playing) endSlip()
            }
            Order.CueDown -> when {
                // Back to the cue, and wait there.
                playing && !previewing -> {
                    endSlip()
                    jump(cue, play = false)
                }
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
            is Order.JumpAt -> if (playing && order.at > position) {
                pendingAt = order.at
                pendingTo = order.to
            } else {
                jump(order.to, playing)
            }
            is Order.Move -> {
                position = (position + order.frames).coerceAtLeast(0.0)
                if (!loopStart.isNaN()) {
                    loopStart += order.frames
                    loopEnd += order.frames
                }
                if (!rollStart.isNaN() || braking) slip += order.frames
                pendingAt = Double.NaN
                fade = 0f
            }
            is Order.Loop -> if (order.end > order.start) {
                loopStart = order.start
                loopEnd = order.end
                if (position >= loopEnd) {
                    position = loopStart + (position - loopStart) % (loopEnd - loopStart)
                    fade = 0f
                }
            }
            Order.LoopOff -> {
                loopStart = Double.NaN
                loopEnd = Double.NaN
            }
            is Order.Roll -> if (playing && order.end > order.start) {
                if (rollStart.isNaN() && !braking) slip = position
                rollStart = order.start
                rollEnd = order.end
                if (position >= rollEnd || position < rollStart) {
                    position = rollStart + ((position - rollStart) % (rollEnd - rollStart)).coerceAtLeast(0.0)
                    fade = 0f
                }
            }
            Order.RollOff -> if (!rollStart.isNaN()) {
                rollStart = Double.NaN
                rollEnd = Double.NaN
                if (!braking) jump(slip, playing, keepLoop = true)
            }
            is Order.Brake -> when {
                order.on && playing && !braking -> {
                    if (rollStart.isNaN()) slip = position
                    braking = true
                }
                !order.on && braking -> {
                    braking = false
                    if (rollStart.isNaN()) jump(slip, playing, keepLoop = true)
                }
            }
        }
    }

    /** A roll or a brake stops with the deck: what was under it is lost. */
    private fun endSlip() {
        rollStart = Double.NaN
        rollEnd = Double.NaN
        braking = false
    }

    private fun clearLoops() {
        loopStart = Double.NaN
        loopEnd = Double.NaN
        endSlip()
        pendingAt = Double.NaN
    }

    private fun jump(frame: Double, play: Boolean, keepLoop: Boolean = false) {
        if (frame != position) fade = 0f
        position = frame.coerceAtLeast(0.0)
        playing = play
        previewing = false
        phaseToCatch = 0.0
        pendingAt = Double.NaN
        if (!keepLoop && !loopStart.isNaN() && (position < loopStart || position >= loopEnd)) {
            loopStart = Double.NaN
            loopEnd = Double.NaN
        }
        if (!play) speed = 0.0
    }

    private fun rateOf() = samples?.rate ?: outRate

    private fun publish() {
        shownPosition = position
        shownSpeed = speed
        shownPlaying = playing
        shownCue = cue
        val rolling = !rollStart.isNaN()
        shownLoopStart = if (rolling) rollStart else loopStart
        shownLoopEnd = if (rolling) rollEnd else loopEnd
        shownRolling = rolling
        shownBraking = braking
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
        /**
         * Platter steps in one turn. Estimated from E4 (2026-12-26), to be measured with a
         * whole turn: Mixxx says 128, which the speed of the messages seen rules out.
         */
        const val TICKS_PER_REV = 720.0

        /** Below this share of its speed, a deck is starting or stopping: no key lock. */
        const val MIN_LOCKED_SPEED = 0.5

        /** A record at 33⅓ rpm. */
        const val REVS_PER_S = (33.0 + 1.0 / 3.0) / 60.0

        const val NUDGE_PER_TICK = 0.004
        const val MAX_BEND = 0.12

        /** The screen's bend buttons: 4 %, as rekordbox's. */
        const val HELD_BEND = 0.04
        const val BEND_DECAY = 0.85

        const val SCRATCH_FOLLOW = 0.004
        const val MOTOR_FOLLOW = 0.01

        /** A turntable's stop button: some half a second to standstill. */
        const val BRAKE_FOLLOW = 0.18

        /** How long sync takes to bring the beats together, and how much faster it may go. */
        const val CATCH_S = 0.4
        const val MAX_CATCH = 0.05

        const val AT_CUE_S = 0.02

        /** Some two milliseconds to come back after a jump. */
        const val FADE_STEP = 1f / 96
    }
}
