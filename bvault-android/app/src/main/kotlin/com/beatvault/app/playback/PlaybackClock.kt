package com.beatvault.app.playback

import kotlin.math.abs

/**
 * Where the music is, without the stumbles of what the player says. Every few seconds it
 * finds out that it was some hundredths off, one way or the other, while the sound went on
 * evenly: so this moves at the speed of the music, and gets closer to what it says little by little.
 *
 * Jumps can't be told from stumbles by their size: whoever knows of one calls [restart].
 */
internal class PlaybackClock {
    private var startedAt = Double.NaN
    private var lastAt = 0.0
    private var position = 0.0

    fun restart() { startedAt = Double.NaN }

    /** At [now], the player saying it is at [real]. In milliseconds. */
    fun at(now: Double, real: Double): Double {
        if (startedAt.isNaN()) {
            startedAt = now
            position = real
        } else {
            val elapsed = now - lastAt
            position += elapsed
            val error = real - position
            // It knows little at first; later, one more opinion weighs less.
            val settle = ((now - startedAt) / 2).coerceIn(MIN_SETTLE_MS, MAX_SETTLE_MS)
            position = if (abs(error) > LOST_MS) real else position + error * (elapsed / settle).coerceAtMost(1.0)
        }
        lastAt = now
        return position
    }

    private companion object {
        const val MIN_SETTLE_MS = 250.0
        const val MAX_SETTLE_MS = 3_000.0

        /** No stumble is this big. */
        const val LOST_MS = 1_000.0
    }
}
