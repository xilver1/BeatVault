package com.beatvault.app.dj

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A second-order filter, by the formulas of Robert Bristow-Johnson's "Audio EQ Cookbook".
 * Stereo: each side keeps its own memory. Only the audio thread touches it.
 */
class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private val z1 = DoubleArray(2)
    private val z2 = DoubleArray(2)

    /** Lets everything through as it is. */
    fun bypass() = set(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

    fun lowShelf(rate: Int, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / 2 * sqrt(2.0)
        val k = 2 * sqrt(a) * alpha
        set(
            a * ((a + 1) - (a - 1) * cos(w) + k),
            2 * a * ((a - 1) - (a + 1) * cos(w)),
            a * ((a + 1) - (a - 1) * cos(w) - k),
            (a + 1) + (a - 1) * cos(w) + k,
            -2 * ((a - 1) + (a + 1) * cos(w)),
            (a + 1) + (a - 1) * cos(w) - k,
        )
    }

    fun highShelf(rate: Int, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / 2 * sqrt(2.0)
        val k = 2 * sqrt(a) * alpha
        set(
            a * ((a + 1) + (a - 1) * cos(w) + k),
            -2 * a * ((a - 1) + (a + 1) * cos(w)),
            a * ((a + 1) + (a - 1) * cos(w) - k),
            (a + 1) - (a - 1) * cos(w) + k,
            2 * ((a - 1) - (a + 1) * cos(w)),
            (a + 1) - (a - 1) * cos(w) - k,
        )
    }

    fun peaking(rate: Int, hz: Double, q: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / (2 * q)
        set(1 + alpha * a, -2 * cos(w), 1 - alpha * a, 1 + alpha / a, -2 * cos(w), 1 - alpha / a)
    }

    fun lowPass(rate: Int, hz: Double, q: Double) {
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / (2 * q)
        val c = cos(w)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }

    fun highPass(rate: Int, hz: Double, q: Double) {
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / (2 * q)
        val c = cos(w)
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0
        b1 = nb1 / na0
        b2 = nb2 / na0
        a1 = na1 / na0
        a2 = na2 / na0
    }

    /** Transposed direct form II: steady when the coefficients change between blocks. */
    fun process(x: Float, side: Int): Float {
        val y = b0 * x + z1[side]
        z1[side] = b1 * x - a1 * y + z2[side]
        z2[side] = b2 * x - a2 * y
        return y.toFloat()
    }

    fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }
}

/** How the knobs and faders of a mixer turn into gains. All take and give 0..1 unless said. */
object Curves {
    /** Below this, a band is gone: a DJ's EQ cuts, it does not just lower. */
    const val KILL_DB = -40.0
    const val BOOST_DB = 6.0

    /** An EQ knob: the middle leaves the band as it is, left cuts it all, right adds 6 dB. */
    fun eqDb(knob: Float): Double = when {
        knob >= 0.5f -> (knob - 0.5) * 2 * BOOST_DB
        else -> {
            // Most of the travel for what is heard; the last bit takes it away.
            val down = (0.5 - knob) * 2
            if (down >= 0.98) KILL_DB else 20 * kotlin.math.log10(1 - down * 0.995)
        }
    }

    /** A channel fader: logarithmic as on a mixer, so the middle is already well down. */
    fun fader(position: Float): Float = position * position

    /** Both decks at full in the middle; each one fades out over its half. */
    fun crossfaderA(position: Float): Float = if (position <= 0.5f) 1f else cos((position - 0.5) * PI).toFloat()
    fun crossfaderB(position: Float): Float = if (position >= 0.5f) 1f else cos((0.5 - position) * PI).toFloat()

    /** Within this of the middle, the filter knob does nothing. */
    const val FILTER_DEAD = 0.03f

    /**
     * One filter knob: left of the middle a low-pass closing down to 80 Hz, right a high-pass
     * opening up to 6 kHz. Null in the middle. Negative hertz is a low-pass.
     */
    fun filterHz(knob: Float): Double? {
        val off = knob - 0.5f
        if (kotlin.math.abs(off) <= FILTER_DEAD) return null
        val amount = ((kotlin.math.abs(off) - FILTER_DEAD) / (0.5f - FILTER_DEAD)).toDouble().coerceIn(0.0, 1.0)
        return if (off < 0) -(20_000.0 * (80.0 / 20_000.0).pow(amount)) else 20.0 * (6_000.0 / 20.0).pow(amount)
    }

    /** Never above full scale, and untouched below 0.8 of it. */
    fun limit(x: Float): Float {
        val a = kotlin.math.abs(x)
        if (a <= KNEE) return x
        val over = a - KNEE
        val soft = KNEE + (1 - KNEE) * (over / (over + (1 - KNEE)))
        return if (x < 0) -soft else soft
    }

    private const val KNEE = 0.8f
}

/** The three bands and the filter of one channel, set from knobs between blocks. */
class ChannelStrip(private val rate: Int) {
    private val low = Biquad()
    private val mid = Biquad()
    private val high = Biquad()
    private val filter = Biquad()
    private var lastLow = Float.NaN
    private var lastMid = Float.NaN
    private var lastHigh = Float.NaN
    private var lastFilter = Float.NaN
    private var filtering = false

    fun set(lowKnob: Float, midKnob: Float, highKnob: Float, filterKnob: Float) {
        if (lowKnob != lastLow) {
            low.lowShelf(rate, 250.0, Curves.eqDb(lowKnob))
            lastLow = lowKnob
        }
        if (midKnob != lastMid) {
            mid.peaking(rate, 1_000.0, 0.7, Curves.eqDb(midKnob))
            lastMid = midKnob
        }
        if (highKnob != lastHigh) {
            high.highShelf(rate, 4_000.0, Curves.eqDb(highKnob))
            lastHigh = highKnob
        }
        if (filterKnob != lastFilter) {
            lastFilter = filterKnob
            val hz = Curves.filterHz(filterKnob)
            val was = filtering
            filtering = hz != null
            when {
                hz == null -> filter.bypass()
                hz < 0 -> filter.lowPass(rate, -hz, 0.9)
                else -> filter.highPass(rate, hz, 0.9)
            }
            // From off, the memory of another filter would be a click.
            if (!was && filtering) filter.reset()
        }
    }

    fun process(x: Float, side: Int): Float {
        var y = high.process(mid.process(low.process(x, side), side), side)
        if (filtering) y = filter.process(y, side)
        return y
    }
}
