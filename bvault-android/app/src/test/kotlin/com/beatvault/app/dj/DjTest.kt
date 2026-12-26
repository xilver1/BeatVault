package com.beatvault.app.dj

import com.beatvault.core.marks.Grid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class DjTest {
    private fun msg(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    /** A ramp, so that where the deck reads tells where it is. */
    private class Ramp(override val rate: Int = 48_000, override val length: Long = 480_000) : Samples {
        override fun at(frame: Long, side: Int): Float = if (frame in 0 until length) frame / length.toFloat() else 0f
    }

    private fun Deck.run(blocks: Int, frames: Int = 240) {
        val out = FloatArray(2 * frames)
        repeat(blocks) { render(out, frames) }
    }

    @Test
    fun `the mapping reads buttons, the shift and the platter`() {
        val m = Ddj200Mapping()
        assertEquals(DjInput.Play(0), m.read(msg(0x90, 0x0B, 0x7F)))
        assertNull(m.read(msg(0x90, 0x0B, 0x00)))
        assertEquals(DjInput.Cue(1, true), m.read(msg(0x91, 0x0C, 0x7F)))
        assertEquals(DjInput.Cue(1, false), m.read(msg(0x91, 0x0C, 0x00)))
        // Shift + Cue is back to the start.
        assertNull(m.read(msg(0x91, 0x3F, 0x7F)))
        assertEquals(DjInput.ToStart(1), m.read(msg(0x91, 0x0C, 0x7F)))
        assertEquals(DjInput.Pad(0, 3, shift = false, down = true), m.read(msg(0x97, 0x03, 0x7F)))
        assertEquals(DjInput.Pad(1, 0, shift = true, down = true), m.read(msg(0x9A, 0x00, 0x7F)))
        // The top of the platter scratches only while it is held.
        assertEquals(DjInput.Nudge(0, 2), m.read(msg(0xB0, 0x22, 66)))
        assertEquals(DjInput.Touch(0, true), m.read(msg(0x90, 0x36, 0x7F)))
        assertEquals(DjInput.Scratch(0, -3), m.read(msg(0xB0, 0x22, 61)))
        assertEquals(DjInput.Nudge(1, 1), m.read(msg(0xB1, 0x21, 65)))
        assertEquals(DjInput.HeadphonesMaster, m.read(msg(0x96, 0x63, 0x7F)))
    }

    @Test
    fun `faders join their two halves`() {
        val m = Ddj200Mapping()
        val coarse = m.read(msg(0xB0, 0x13, 64)) as DjInput.Level
        assertEquals(DjInput.Control.Volume, coarse.control)
        assertEquals(64 * 128 / 16_383f, coarse.value, 1e-6f)
        val fine = m.read(msg(0xB0, 0x33, 127)) as DjInput.Level
        assertEquals((64 * 128 + 127) / 16_383f, fine.value, 1e-6f)
        val filter = m.read(msg(0xB6, 0x18, 127)) as DjInput.Level
        assertEquals(DjInput.Control.Filter, filter.control)
        assertEquals(1, filter.deck)
        assertEquals(DjInput.Control.Crossfader, (m.read(msg(0xB6, 0x1F, 0)) as DjInput.Level).control)
        // A fine half alone means nothing.
        assertNull(Ddj200Mapping().read(msg(0xB1, 0x27, 5)))
    }

    @Test
    fun `a deck plays at its tempo and stops at the end`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Play)
        deck.run(400) // two seconds
        // It reaches speed in a few milliseconds.
        assertEquals(96_000.0, deck.shownPosition, 600.0)
        deck.tempo = 1.0
        deck.run(200)
        assertEquals(96_000.0 + 48_000 * 1.08, deck.shownPosition, 900.0)
        deck.run(2_000)
        assertEquals(480_000.0, deck.shownPosition, 0.0)
        assertFalse(deck.shownPlaying)
    }

    @Test
    fun `cue sets the point when paused, goes back to it when playing, and previews while held`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Jump(24_000.0, play = false))
        deck.send(Deck.Order.CueDown)
        deck.send(Deck.Order.CueUp)
        deck.run(1)
        assertEquals(24_000.0, deck.shownCue, 0.0)
        assertTrue(deck.atCue)
        // Held at the cue point: it plays, and lifting takes it back.
        deck.send(Deck.Order.CueDown)
        deck.run(100)
        assertTrue(deck.shownPlaying)
        assertTrue(deck.shownPosition > 30_000)
        deck.send(Deck.Order.CueUp)
        deck.run(1)
        assertFalse(deck.shownPlaying)
        assertEquals(24_000.0, deck.shownPosition, 0.0)
        // Playing, cue goes back and stops.
        deck.send(Deck.Order.Play)
        deck.run(100)
        deck.send(Deck.Order.CueDown)
        deck.run(1)
        assertFalse(deck.shownPlaying)
        assertEquals(24_000.0, deck.shownPosition, 0.0)
    }

    @Test
    fun `a held platter stops the record and moves it with the hand`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 200_000.0))
        deck.send(Deck.Order.Play)
        deck.run(100)
        deck.touched = true
        deck.run(20)
        val held = deck.shownPosition
        deck.run(20)
        assertEquals(held, deck.shownPosition, 5.0)
        // A whole turn back is 1.8 s of a record at 33⅓.
        val steps = 90
        repeat(steps) {
            deck.scratch(-(Deck.TICKS_PER_REV / steps).toInt())
            deck.run(1)
        }
        deck.run(40)
        assertEquals(held - 48_000 / Deck.REVS_PER_S, deck.shownPosition, 500.0)
    }

    @Test
    fun `curves of the mixer`() {
        assertEquals(0.0, Curves.eqDb(0.5f), 1e-9)
        assertEquals(6.0, Curves.eqDb(1f), 1e-9)
        assertEquals(Curves.KILL_DB, Curves.eqDb(0f), 1e-9)
        assertNull(Curves.filterHz(0.5f))
        assertEquals(-80.0, Curves.filterHz(0f)!!, 0.5)
        assertEquals(6_000.0, Curves.filterHz(1f)!!, 1.0)
        assertEquals(1f, Curves.crossfaderA(0.5f), 0f)
        assertEquals(1f, Curves.crossfaderB(0.5f), 0f)
        assertEquals(0f, Curves.crossfaderB(0f), 1e-6f)
        assertEquals(0f, Curves.crossfaderA(1f), 1e-6f)
        assertEquals(0.5f, Curves.limit(0.5f), 0f)
        assertTrue(Curves.limit(3f) < 1f)
        assertTrue(Curves.limit(-3f) > -1f)
    }

    @Test
    fun `the kill takes a band away`() {
        val rate = 48_000
        fun level(hz: Double, low: Float): Double {
            val strip = ChannelStrip(rate)
            strip.set(low, 0.5f, 0.5f, 0.5f)
            var sum = 0.0
            for (i in 0 until rate) {
                val y = strip.process(sin(2 * PI * hz * i / rate).toFloat(), 0)
                if (i > rate / 2) sum += y * y
            }
            return sqrt(sum / (rate / 2))
        }
        val flat = level(60.0, 0.5f)
        assertEquals(sqrt(0.5), flat, 0.02)
        assertTrue(level(60.0, 0f) < flat / 20)
        // The highs stay.
        assertEquals(sqrt(0.5), level(8_000.0, 0f), 0.05)
    }

    @Test
    fun `the split cable gets the headphones on one side and the master on the other`() {
        val controls = MixerControls()
        val mixer = Mixer(48_000, controls)
        val a = FloatArray(2 * 4) { 0.4f }
        val b = FloatArray(2 * 4) { -0.2f }
        val out = FloatArray(2 * 4)
        controls.routing = Routing.Split
        controls.crossfader = 0f // only A in the master
        controls.cue[1] = true // B in the headphones
        controls.changed()
        // Twice: the faders glide over the first block.
        mixer.mix(arrayOf(a.copyOf(), b.copyOf()), out, 4)
        mixer.mix(arrayOf(a.copyOf(), b.copyOf()), out, 4)
        assertEquals(-0.2f, out[6], 0.01f) // left: B, cued
        assertEquals(0.4f, out[7], 0.01f) // right: A, the master
        controls.routing = Routing.Stereo
        mixer.mix(arrayOf(a.copyOf(), b.copyOf()), out, 4)
        assertEquals(0.4f, out[6], 0.01f)
        assertEquals(0.4f, out[7], 0.01f)
    }

    @Test
    fun `sync matches tempos, also at double or half`() {
        val mine = Grid(bpm = 125.0, downbeatMs = 0.0)
        assertEquals((128.0 / 125 - 1) / Deck.TEMPO_RANGE, DjEngine.matchingTempo(mine, Grid(128.0, 0.0), 0.0)!!, 1e-9)
        assertEquals((128.0 / 125 - 1) / Deck.TEMPO_RANGE, DjEngine.matchingTempo(mine, Grid(64.0, 0.0), 0.0)!!, 1e-9)
        assertNull(DjEngine.matchingTempo(mine, Grid(100.0, 0.0), 0.0))
        // The other deck's own tempo counts.
        assertEquals(0.0, DjEngine.matchingTempo(mine, Grid(120.0, 0.0), (125.0 / 120 - 1) / Deck.TEMPO_RANGE)!!, 1e-9)
    }

    @Test
    fun `phase goes the nearest way`() {
        assertEquals(0.25, DjEngine.phaseError(10.0, 3.25), 1e-9)
        assertEquals(-0.25, DjEngine.phaseError(10.25, 3.0), 1e-9)
        assertTrue(abs(DjEngine.phaseError(1.9, 7.1)) <= 0.2 + 1e-9)
        assertEquals(0.0, DjEngine.phaseError(4.5, 9.5), 1e-9)
    }

    @Test
    fun `tempo fader`() {
        assertEquals(-1.0, DjEngine.tempoOf(0f), 1e-9)
        assertEquals(0.0, DjEngine.tempoOf(0.5f), 1e-9)
        assertEquals(1.0, DjEngine.tempoOf(1f), 1e-9)
    }
}

class LocalWaveformTest {
    private class Tone(val hz: Double, val amp: Float, override val rate: Int = 44_100, override val length: Long = 44_100) : Samples {
        override fun at(frame: Long, side: Int): Float = (amp * kotlin.math.sin(2 * PI * hz * frame / rate)).toFloat()
    }

    @Test
    fun `columns say how loud and which band leads`() {
        val bass = LocalWaveform(44_100).apply { add(Tone(60.0, 0.9f), 0, 44_100) }.waveform()
        assertEquals(150.0, bass.size.toDouble(), 1.0)
        assertEquals(0.9f, bass.height(100), 0.1f)
        assertEquals(7, bass.low(100))
        assertTrue(bass.high(100) <= 1)
        val hiss = LocalWaveform(44_100).apply { add(Tone(9_000.0, 0.3f), 0, 44_100) }.waveform()
        assertEquals(7, hiss.high(100))
        assertTrue(hiss.low(100) <= 1)
        assertTrue(hiss.height(100) < bass.height(100))
    }
}
