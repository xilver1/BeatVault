package com.beatvault.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Milestone M20: what is heard while a finger moves the waveform. */
class PlatterTest {
    private val rate = 44_100

    /** A tone of 1 kHz. */
    private val tone = Pcm { index ->
        ShortArray(2 * Pcm.CHUNK) { (10_000 * sin(2 * PI * 1_000 * (index * Pcm.CHUNK + it / 2) / rate)).toInt().toShort() }
    }

    private fun Platter.play(seconds: Double, hand: (Double) -> Double? = { null }): ShortArray {
        val block = ShortArray(2 * 192)
        val out = ArrayList<Short>()
        while (out.size < 2 * seconds * rate) {
            hand(out.size / 2.0 / rate)?.let { target = it * rate }
            render(block, 192)
            block.forEach(out::add)
        }
        return out.toShortArray()
    }

    private fun ShortArray.left() = filterIndexed { i, _ -> i % 2 == 0 }
    private fun ShortArray.pitch() = left().let { s -> s.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } / (s.size.toDouble() / rate) }
    private fun ShortArray.loudest() = maxOf { abs(it.toInt()) }

    @Test
    fun soundsAsFastAsTheHandMovesBothWays() {
        for (speed in listOf(1.0, 0.5, -1.0, -2.0)) {
            val platter = Platter(rate, rate, tone, 10.0 * rate, exact = true)
            platter.play(0.2) { 10 + speed * it }
            val sound = platter.play(0.5) { 10 + speed * (it + 0.2) }
            assertEquals("at $speed", 1_000 * abs(speed), sound.pitch(), 1_000 * abs(speed) * 0.05)
            assertTrue(sound.loudest() > 8_000)
        }
    }

    @Test
    fun restsExactlyUnderTheNeedleAndInSilence() {
        val platter = Platter(rate, rate, tone, 10.0 * rate, exact = true)
        platter.play(0.5) { 10 - it / 4 }
        platter.play(1.0) { 9.875 }
        assertEquals(9.875 * rate, platter.position, 1.0)
        assertEquals(0, platter.play(0.1).loudest())
    }

    @Test
    fun farAwayItJumpsAndWhatIsMissingIsSilence() {
        val platter = Platter(rate, rate, { if (it * Pcm.CHUNK < 20L * rate) tone.chunk(it) else null }, 0.0, exact = true)
        platter.play(0.6) { 15.0 }
        assertEquals(15.0 * rate, platter.position, 2.0)
        platter.play(0.5) { 60.0 }
        assertEquals(0, platter.play(0.2) { 60 + it }.loudest())
    }

    @Test
    fun soundsTheSameAtTheRateOfThePhone() {
        val platter = Platter(rate, 48_000, tone, 10.0 * rate, exact = true)
        // As fast as the music: a second of it in one of the phone's, at 48 kHz.
        val block = ShortArray(2 * 480)
        val out = (0 until 100).flatMap {
            platter.target = (10 + it / 100.0) * rate
            platter.render(block, 480)
            block.toList()
        }.toShortArray().copyOfRange(2 * 24_000, 2 * 48_000)
        assertEquals(1_000.0, out.pitch() * 48_000 / rate, 50.0)
    }

    @Test
    fun overTheWholeTrackTheMusicGoesOnFromTheFinger() {
        val platter = Platter(rate, rate, tone, 0.0, exact = false)
        platter.play(0.3) { 10 + 100 * it }
        val sound = platter.play(0.5) { 60.0 }
        assertEquals(1_000.0, sound.pitch(), 50.0)
        assertEquals(60.5 * rate, platter.position, 0.05 * rate)

        // It waits for what isn't there, and doesn't skip it.
        val empty = Platter(rate, rate, { null }, 5.0 * rate, exact = false)
        assertEquals(0, empty.play(0.5).loudest())
        assertEquals(5.0 * rate, empty.position, 0.0)
    }

    @Test
    fun neverClicks() {
        val platter = Platter(rate, rate, tone, 10.0 * rate, exact = true)
        val sound = platter.play(1.0) { if (it < 0.3) 10 + it else if (it < 0.6) 50.0 else 50 - (it - 0.6) }.left()
        // The tone itself moves this much from one sample to the next, at its fastest here.
        assertTrue(sound.zipWithNext().maxOf { (a, b) -> abs(a - b) } < 10_000)
        platter.released = true
        platter.play(0.05)
        assertTrue(platter.isSilent)
    }
}
