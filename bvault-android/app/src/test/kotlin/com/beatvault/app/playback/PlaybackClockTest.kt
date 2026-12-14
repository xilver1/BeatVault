package com.beatvault.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackClockTest {
    /** What an emulator's player was off by, at each of its corrections, every three seconds. */
    private val stumbles = listOf(0, -102, -92, 24, -163, -50, 0, -121, 3)
    private fun real(now: Double) = 20_000 + now + stumbles[(now / 3_000).toInt() % stumbles.size]

    @Test
    fun movesAtTheSpeedOfTheMusicWhateverThePlayerSays() {
        val clock = PlaybackClock()
        var last = clock.at(0.0, real(0.0))
        for (frame in 1..1_600) {
            val now = frame * 16.0
            val position = clock.at(now, real(now))
            assertEquals("at $now", 16.0, position - last, 1.7)
            last = position
        }
        assertTrue("near what it says", last - 20_000 - 1_600 * 16 in -160.0..0.0)
    }

    @Test
    fun goesWhereItIsToldAtOnce() {
        val clock = PlaybackClock()
        for (now in 0..5_000 step 16) clock.at(now.toDouble(), now.toDouble())
        clock.restart()
        assertEquals("a hot cue very close", 5_116.0, clock.at(5_016.0, 5_116.0), 0.0)
        assertEquals("nobody said", 90_000.0, clock.at(5_032.0, 90_000.0), 0.0)
    }
}
