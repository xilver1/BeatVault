package com.beatvault.app.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The effects of the pads in FX mode, held while they play: rekordbox's Pad FX, those a
 * phone does well. [Roll] and [Brake] are the deck's own; the rest, the mixer's.
 */
enum class PadFx(val beats: Double) {
    EchoHalf(0.5), Echo(1.0), Reverb(0.0), Flanger(4.0), Trans(0.25), Crush(0.0), Roll(0.25), Brake(0.0);

    val bit: Int get() = 1 shl ordinal
}

/**
 * What the CFX knobs do, chosen for both, as rekordbox's Sound Color FX: in the middle,
 * nothing; to the left darker, to the right thinner.
 */
enum class ColorFx { Filter, Echo, Space, Crush }

/** Goes to [target] in some milliseconds, so that nothing switches on with a click. */
private class Glide(rate: Int, ms: Double = 8.0, initial: Float = 0f) {
    private val step = (1.0 / (ms / 1000 * rate)).toFloat()
    var value = initial
        private set

    fun toward(target: Float): Float {
        value = when {
            value < target -> (value + step).coerceAtMost(target)
            value > target -> (value - step).coerceAtLeast(target)
            else -> value
        }
        return value
    }
}

/** A delay that feeds itself: what goes in comes back, fainter each time. */
class Echo(private val rate: Int, maxSeconds: Double = 2.5) {
    private val size = (rate * maxSeconds).toInt()
    private val left = FloatArray(size)
    private val right = FloatArray(size)
    private var at = 0
    private var delay = rate / 2
    var outL = 0f
        private set
    var outR = 0f
        private set

    fun delayFrames(frames: Double) {
        delay = frames.roundToInt().coerceIn(1, size - 1)
    }

    fun process(l: Float, r: Float, send: Float, feedback: Float) {
        val read = (at - delay + size) % size
        outL = left[read]
        outR = right[read]
        left[at] = l * send + outL * feedback
        right[at] = r * send + outR * feedback
        at = (at + 1) % size
    }

    fun clear() {
        left.fill(0f)
        right.fill(0f)
    }
}

/** A small room, as Schroeder and Moorer built them: four combs and two all-passes a side. */
class Reverb(rate: Int) {
    private val scale = rate / 44_100.0
    private val combs = Array(2) { side -> COMBS.map { FloatArray(((it + side * SPREAD) * scale).toInt()) } }
    private val combAt = Array(2) { IntArray(COMBS.size) }
    private val combStore = Array(2) { FloatArray(COMBS.size) }
    private val passes = Array(2) { side -> PASSES.map { FloatArray(((it + side * SPREAD) * scale).toInt()) } }
    private val passAt = Array(2) { IntArray(PASSES.size) }
    var outL = 0f
        private set
    var outR = 0f
        private set

    fun process(l: Float, r: Float, send: Float) {
        outL = side(0, l * send)
        outR = side(1, r * send)
    }

    private fun side(side: Int, x: Float): Float {
        val input = x * GAIN
        var sum = 0f
        for (c in COMBS.indices) {
            val buf = combs[side][c]
            val i = combAt[side][c]
            val y = buf[i]
            combStore[side][c] = y * (1 - DAMP) + combStore[side][c] * DAMP
            buf[i] = input + combStore[side][c] * ROOM
            combAt[side][c] = (i + 1) % buf.size
            sum += y
        }
        for (p in PASSES.indices) {
            val buf = passes[side][p]
            val i = passAt[side][p]
            val y = buf[i]
            buf[i] = sum + y * 0.5f
            passAt[side][p] = (i + 1) % buf.size
            sum = y - sum
        }
        return sum
    }

    private companion object {
        val COMBS = intArrayOf(1116, 1188, 1277, 1356)
        val PASSES = intArrayOf(556, 441)
        const val SPREAD = 23
        const val GAIN = 0.06f
        const val ROOM = 0.86f
        const val DAMP = 0.3f
    }
}

/** A short delay that sweeps, mixed with what goes in: the jet plane. */
class Flanger(private val rate: Int) {
    private val size = (rate * 0.02).toInt()
    private val left = FloatArray(size)
    private val right = FloatArray(size)
    private var at = 0
    private var phase = 0.0
    var outL = 0f
        private set
    var outR = 0f
        private set

    fun process(l: Float, r: Float, cycleFrames: Double) {
        phase += 2 * PI / cycleFrames.coerceAtLeast(1.0)
        if (phase > 2 * PI) phase -= 2 * PI
        val delay = (0.0005 + 0.004 * (0.5 + 0.5 * sin(phase))) * rate
        val back = at - delay
        val i = kotlin.math.floor(back).toInt()
        val part = (back - i).toFloat()
        val a = (i % size + size) % size
        val b = (a + 1) % size
        val dl = left[a] * (1 - part) + left[b] * part
        val dr = right[a] * (1 - part) + right[b] * part
        left[at] = l + dl * FEEDBACK
        right[at] = r + dr * FEEDBACK
        at = (at + 1) % size
        outL = (l + dl) * 0.6f
        outR = (r + dr) * 0.6f
    }

    fun restart() { phase = 0.0 }

    private companion object {
        const val FEEDBACK = 0.55f
    }
}

/**
 * One channel's effects after its EQ: the CFX knob's, unless it is the filter, which the
 * strip does, and the pads'. Set once a block; then sample by sample. Audio thread only.
 */
class ChannelEffects(private val rate: Int) {
    private val padEcho = Echo(rate)
    private val colorEcho = Echo(rate)
    private val reverb = Reverb(rate)
    private val flanger = Flanger(rate)
    private val tone = Biquad()

    private val echoSend = Glide(rate)
    private val colorSend = Glide(rate, 20.0)
    private val reverbSend = Glide(rate)
    private val flangerMix = Glide(rate)
    private val gate = Glide(rate, 3.0, initial = 1f)
    private val crushMix = Glide(rate)

    private var pads = 0
    private var beat = rate / 2.0
    private var color = ColorFx.Filter
    private var amount = 0f
    private var echoFeedback = 0.5f
    private var transPhase = 0.0
    private var crushBits = 16f
    private var crushEvery = 1
    private var crushCount = 0
    private var heldL = 0f
    private var heldR = 0f
    private var lastTone = Float.NaN

    var outL = 0f
        private set
    var outR = 0f
        private set

    /** [beatFrames] is a beat at the speed the deck plays, in output frames. */
    fun set(padMask: Int, colorFx: ColorFx, knob: Float, beatFrames: Double) {
        val started = padMask and pads.inv()
        pads = padMask
        beat = beatFrames.coerceIn(rate * 0.1, rate * 2.0)
        if ((started and PadFx.Trans.bit) != 0) transPhase = 0.0
        if ((started and PadFx.Flanger.bit) != 0) flanger.restart()
        val echoBeats = if ((padMask and PadFx.EchoHalf.bit) != 0) PadFx.EchoHalf.beats else PadFx.Echo.beats
        if ((padMask and (PadFx.EchoHalf.bit or PadFx.Echo.bit)) != 0) padEcho.delayFrames(beat * echoBeats)
        color = colorFx
        val off = knob - 0.5f
        amount = ((abs(off) - Curves.FILTER_DEAD) / (0.5f - Curves.FILTER_DEAD)).coerceIn(0f, 1f)
        if (color == ColorFx.Echo) {
            colorEcho.delayFrames(beat * 0.75)
            echoFeedback = 0.35f + 0.4f * amount
        }
        // Left of the middle the echo and the room are darker; right, thinner.
        val toneKnob = if (amount == 0f) 0.5f else 0.5f + 0.5f * (if (off < 0) -1 else 1) * (0.3f + 0.5f * amount)
        if (toneKnob != lastTone) {
            lastTone = toneKnob
            val hz = Curves.filterHz(toneKnob)
            when {
                hz == null -> tone.bypass()
                hz < 0 -> tone.lowPass(rate, -hz, 0.7)
                else -> tone.highPass(rate, hz, 0.7)
            }
        }
        val crushing = when {
            (padMask and PadFx.Crush.bit) != 0 -> 0.75f
            color == ColorFx.Crush -> amount
            else -> 0f
        }
        crushBits = 16f - 12f * crushing
        crushEvery = 1 + (crushing * 11).roundToInt()
    }

    fun process(l: Float, r: Float) {
        var x = l
        var y = r

        val crush = crushMix.toward(if (crushEvery > 1 || crushBits < 15.5f) 1f else 0f)
        if (crush > 0f) {
            if (crushCount++ % crushEvery == 0) {
                val steps = 2f.pow(crushBits)
                heldL = (x * steps).roundToInt() / steps
                heldR = (y * steps).roundToInt() / steps
            }
            x += (heldL - x) * crush
            y += (heldR - y) * crush
        }

        val flange = flangerMix.toward(if ((pads and PadFx.Flanger.bit) != 0) 1f else 0f)
        if (flange > 0f) {
            flanger.process(x, y, beat * PadFx.Flanger.beats)
            x += (flanger.outL - x) * flange
            y += (flanger.outR - y) * flange
        }

        // The echoes and the room go on after the pad is let go, dying away.
        val echoing = (pads and (PadFx.EchoHalf.bit or PadFx.Echo.bit)) != 0
        padEcho.process(x, y, echoSend.toward(if (echoing) 1f else 0f), PAD_FEEDBACK)
        var wetL = padEcho.outL * PAD_WET
        var wetR = padEcho.outR * PAD_WET

        val colorWet = if (color == ColorFx.Echo || color == ColorFx.Space) amount else 0f
        val send = colorSend.toward(colorWet)
        colorEcho.process(x, y, if (color == ColorFx.Echo) send else 0f, echoFeedback)
        val room = reverbSend.toward(if ((pads and PadFx.Reverb.bit) != 0) 1f else 0f)
        reverb.process(x, y, maxOf(room, if (color == ColorFx.Space) send else 0f))
        val coloredL = tone.process(colorEcho.outL + reverb.outL * REVERB_WET, 0)
        val coloredR = tone.process(colorEcho.outR + reverb.outR * REVERB_WET, 1)
        wetL += coloredL
        wetR += coloredR

        val g = if ((pads and PadFx.Trans.bit) != 0) {
            transPhase += 1.0 / (beat * PadFx.Trans.beats)
            if (transPhase >= 1) transPhase -= 1
            gate.toward(if (transPhase < 0.5) 1f else 0f)
        } else {
            gate.toward(1f)
        }
        outL = x * g + wetL
        outR = y * g + wetR
    }

    private companion object {
        const val PAD_FEEDBACK = 0.55f
        const val PAD_WET = 0.7f
        const val REVERB_WET = 1f
    }
}
