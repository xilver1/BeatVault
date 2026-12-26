package com.beatvault.app.lab

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** D0 of the DJ research: what the laboratory reads from the DDJ-200 and what it plays. */
class LabTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun aPacketWithSeveralMessagesIsSplit() {
        val messages = MidiParser().feed(bytes(0x90, 0x0B, 0x7F, 0xB0, 0x13, 0x40, 0xB0, 0x33, 0x01))
        assertEquals(listOf("90 0B 7F", "B0 13 40", "B0 33 01"), messages.map { it.hex() })
    }

    @Test
    fun runningStatusAndClockBetweenBytesAreUnderstood() {
        val parser = MidiParser()
        val messages = parser.feed(bytes(0xB0, 0x21, 0x41, 0xF8, 0x22, 0x3F)) + parser.feed(bytes(0x21, 0x40))
        assertEquals(listOf("B0 21 41", "F8", "B0 22 3F", "B0 21 40"), messages.map { it.hex() })
    }

    @Test
    fun aSysExInPiecesComesOutWhole() {
        val parser = MidiParser()
        assertTrue(parser.feed(bytes(0xF0, 0x00, 0x40)).isEmpty())
        val messages = parser.feed(bytes(0x05, 0xF7, 0x91, 0x0C, 0x00))
        assertEquals(listOf("F0 00 40 05 F7", "91 0C 00"), messages.map { it.hex() })
    }

    @Test
    fun theDdj200ControlsHaveNames() {
        assertEquals("Play D1", Ddj200.name(bytes(0x90, 0x0B, 0x7F)))
        assertEquals("Cue D2", Ddj200.name(bytes(0x91, 0x0C, 0x7F)))
        assertEquals("Pad 3 D2", Ddj200.name(bytes(0x99, 0x02, 0x7F)))
        assertEquals("Shift+Pad 1 D1", Ddj200.name(bytes(0x98, 0x00, 0x7F)))
        assertEquals("Volumen D1 (fino)", Ddj200.name(bytes(0xB0, 0x33, 0x00)))
        assertEquals("Crossfader", Ddj200.name(bytes(0xB6, 0x1F, 0x00)))
        assertEquals("Shift D2", Ddj200.name(bytes(0x91, 0x3F, 0x7F)))
        assertEquals("Cascos: master", Ddj200.name(bytes(0x96, 0x63, 0x7F)))
        assertNull(Ddj200.name(bytes(0x92, 0x01, 0x7F)))
        assertEquals("90 0B 7F  Play D1 ↓", describe(bytes(0x90, 0x0B, 0x7F)))
        assertEquals("B1 22 3E  Plato (arriba) D2 -2", describe(bytes(0xB1, 0x22, 0x3E)))
    }

    @Test
    fun theAskForPositionsIsMixxxs() {
        assertEquals("F0 00 40 05 00 00 02 0A 00 03 01 F7", Ddj200.ASK_POSITIONS.hex())
    }

    @Test
    fun statsJoinFourteenBitsAndLeavePausesOutOfThePace() {
        val stats = MidiStats()
        val ms = 1_000_000L
        stats.add(bytes(0xB0, 0x13, 0x40), 0)
        stats.add(bytes(0xB0, 0x33, 0x05), 1 * ms)
        stats.add(bytes(0xB0, 0x21, 0x41), 10 * ms)
        stats.add(bytes(0xB0, 0x21, 0x41), 12 * ms)
        stats.add(bytes(0xB0, 0x21, 0x41), 16 * ms)
        // A pause of the hand, not the controller's pace.
        stats.add(bytes(0xB0, 0x21, 0x3F), 2_000 * ms)
        val platter = stats.controls().first { it.key == "Plato (lado) D1" }
        assertEquals(4, platter.count)
        assertEquals(2.0, platter.minGapMs, 1e-9)
        assertEquals(3.0, platter.meanGapMs, 1e-9)
        assertEquals(4.0, platter.maxGapMs, 1e-9)
        assertEquals("-1", platter.lastValue)
        assertEquals("${(0x40 shl 7) or 5}/16383", stats.controls().first { it.key == "Volumen D1 (fino)" }.lastValue)
        assertEquals(1, stats.perSecond(2_000 * ms))
        assertEquals(6, stats.total)
    }

    @Test
    fun aToneOnTheLeftLeavesTheRightSilent() {
        val synth = LabSynth(48_000).apply { tone = Tone.Left }
        val out = FloatArray(2 * 480)
        synth.fill(out, 480)
        val left = out.filterIndexed { i, _ -> i % 2 == 0 }
        val right = out.filterIndexed { i, _ -> i % 2 == 1 }
        assertEquals(LabSynth.TONE_LEVEL, left.maxOf { abs(it) }.toDouble(), 0.01)
        assertTrue(right.all { it == 0f })
        // 10 ms of 1 kHz, starting at zero: nine rising crossings inside.
        assertEquals(9, left.zipWithNext().count { (a, b) -> a < 0 && b >= 0 })
    }

    @Test
    fun theClickStartsAtFullStrengthAndLastsFourMilliseconds() {
        val synth = LabSynth(48_000)
        synth.click()
        val out = FloatArray(2 * 480)
        synth.fill(out, 480)
        assertArrayEquals(floatArrayOf(LabSynth.CLICK_LEVEL, LabSynth.CLICK_LEVEL), out.copyOf(2), 0f)
        val sounding = out.toList().chunked(2).indexOfLast { it[0] != 0f } + 1
        assertEquals(192, sounding)
    }

    @Test
    fun whenAFrameIsHeardFollowsAndroidsLastReport() {
        // Frame 48 000 left at 5 s; frame 48 480 leaves 10 ms later.
        assertEquals(5_010_000_000L, heardAt(48_480, 48_000, 5_000_000_000L, 48_000))
        assertEquals(Spread(3, 10.0, 20.0, 30.0), Spread.of(listOf(10.0, 30.0, 20.0)))
        assertNull(Spread.of(emptyList()))
    }
}
