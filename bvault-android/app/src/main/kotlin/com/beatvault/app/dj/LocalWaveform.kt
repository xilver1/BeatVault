package com.beatvault.app.dj

import com.beatvault.core.player.Waveform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A track's waveform worked out on the phone from its sound, for the tracks the server has
 * none for (those analyzed before it was drawn). Same columns as the server's: how high, and
 * how much of it is bass, mids and highs, the leading one at 7. Fed in order, a piece at a time.
 */
class LocalWaveform(rate: Int) {
    private val perColumn = rate.toDouble() / Waveform.COLUMNS_PER_SECOND
    private val lowCoef = 1 - exp(-2 * PI * LOW_HZ / rate)
    private val midCoef = 1 - exp(-2 * PI * MID_HZ / rate)
    private var low = 0.0
    private var belowHigh = 0.0

    private var packed = ByteArray(2 * 1024)
    private var columns = 0
    private var frames = 0L
    private var peak = 0f
    private var lows = 0.0
    private var mids = 0.0
    private var highs = 0.0

    /** Adds [count] frames of [samples] from [from]. */
    fun add(samples: Samples, from: Long, count: Long) {
        for (f in from until from + count) {
            val l = samples.at(f, 0)
            val r = samples.at(f, 1)
            val x = if (l.isNaN() || r.isNaN()) 0.0 else (l + r) / 2.0
            low += lowCoef * (x - low)
            belowHigh += midCoef * (x - belowHigh)
            val mid = belowHigh - low
            val high = x - belowHigh
            lows += low * low
            mids += mid * mid
            highs += high * high
            peak = maxOf(peak, abs(x.toFloat()))
            frames++
            if (frames >= (columns + 1) * perColumn) close()
        }
    }

    private fun close() {
        val lowRms = sqrt(lows)
        val midRms = sqrt(mids)
        val highRms = sqrt(highs)
        val lead = maxOf(lowRms, midRms, highRms)
        fun share(v: Double) = if (lead > 0) (v / lead * 7).roundToInt().coerceIn(0, 7) else 0
        // The server's heights are squared: see [Waveform.height].
        val height = (peak.coerceIn(0f, 1f).let { it * it } * 31).roundToInt()
        val column = (share(lowRms) shl 13) or (share(midRms) shl 10) or (share(highRms) shl 7) or (height shl 2)
        if (2 * columns + 2 > packed.size) packed = packed.copyOf(packed.size * 2)
        packed[2 * columns] = (column shr 8).toByte()
        packed[2 * columns + 1] = column.toByte()
        columns++
        peak = 0f
        lows = 0.0
        mids = 0.0
        highs = 0.0
    }

    val size: Int get() = columns

    /** What there is so far. */
    fun waveform(): Waveform = Waveform(packed.copyOf(2 * columns))

    private companion object {
        const val LOW_HZ = 200.0
        const val MID_HZ = 2_500.0
    }
}
