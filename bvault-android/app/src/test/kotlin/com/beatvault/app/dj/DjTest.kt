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
        // Shift + Cue is back to the start; Shift + Sync, the next tempo range.
        assertEquals(DjInput.Shift(1, true), m.read(msg(0x91, 0x3F, 0x7F)))
        assertEquals(DjInput.ToStart(1), m.read(msg(0x91, 0x0C, 0x7F)))
        assertEquals(DjInput.TempoRange(1), m.read(msg(0x91, 0x58, 0x7F)))
        assertEquals(DjInput.Shift(1, false), m.read(msg(0x91, 0x3F, 0x00)))
        assertEquals(DjInput.Sync(1), m.read(msg(0x91, 0x58, 0x7F)))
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
        deck.pitch = 0.08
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
    fun `a recording gets the master in stereo, whatever goes to the headphones`() {
        val controls = MixerControls()
        val mixer = Mixer(48_000, controls)
        val a = FloatArray(2 * 4) { if (it % 2 == 0) 0.4f else 0.1f }
        val b = FloatArray(2 * 4) { -0.2f }
        val out = FloatArray(2 * 4)
        val master = FloatArray(2 * 4)
        controls.routing = Routing.Split
        controls.crossfader = 0f
        controls.cue[1] = true
        controls.changed()
        repeat(2) { mixer.mix(arrayOf(a.copyOf(), b.copyOf()), out, 4, master) }
        // Out of the cable, mono with B cued; the recording, A's left and right as they are.
        assertEquals(-0.2f, out[6], 0.01f)
        assertEquals(0.4f, master[6], 0.01f)
        assertEquals(0.1f, master[7], 0.01f)
    }

    @Test
    fun `the recording's ring passes frames on in order, and drops what doesn't fit`() {
        val ring = FrameRing(4) // eight values
        ring.write(floatArrayOf(1f, 2f, 3f, 4f), 2)
        ring.write(floatArrayOf(5f, 6f, 7f, 8f, 9f, 10f), 3) // doesn't fit
        assertEquals(3L, ring.dropped)
        val into = FloatArray(3)
        // Whole frames only: three values room is one frame.
        assertEquals(2, ring.read(into))
        assertEquals(listOf(1f, 2f), into.take(2))
        ring.write(floatArrayOf(5f, 6f, 7f, 8f, 9f, 10f), 3) // round the end
        val all = FloatArray(16)
        assertEquals(8, ring.read(all))
        assertEquals(listOf(3f, 4f, 5f, 6f, 7f, 8f, 9f, 10f), all.take(8))
        assertEquals(0, ring.read(all))
    }

    @Test
    fun `the master goes to the encoder as 16-bit samples, clipped`() {
        val bytes = ByteArray(8)
        toPcm16(floatArrayOf(0f, 1f, -1f, 2f), 4, bytes)
        assertEquals(0, bytes[0].toInt())
        assertEquals(Short.MAX_VALUE.toInt(), (bytes[2].toInt() and 0xFF) or (bytes[3].toInt() shl 8))
        assertEquals(-Short.MAX_VALUE.toInt(), (bytes[4].toInt() and 0xFF) or (bytes[5].toInt() shl 8))
        assertEquals(Short.MAX_VALUE.toInt(), (bytes[6].toInt() and 0xFF) or (bytes[7].toInt() shl 8))
    }

    @Test
    fun `sync matches tempos, also at double or half, within the range`() {
        val mine = Grid(bpm = 125.0, downbeatMs = 0.0)
        assertEquals(128.0 / 125 - 1, DjEngine.matchingPitch(mine, Grid(128.0, 0.0), 0.0, 0.06)!!, 1e-9)
        assertEquals(128.0 / 125 - 1, DjEngine.matchingPitch(mine, Grid(64.0, 0.0), 0.0, 0.06)!!, 1e-9)
        assertNull(DjEngine.matchingPitch(mine, Grid(100.0, 0.0), 0.0, 0.16))
        // Wide reaches it.
        assertEquals(-0.2, DjEngine.matchingPitch(mine, Grid(100.0, 0.0), 0.0, 1.0)!!, 1e-9)
        // The other deck's own tempo counts.
        assertEquals(0.0, DjEngine.matchingPitch(mine, Grid(120.0, 0.0), 125.0 / 120 - 1, 0.1)!!, 1e-9)
    }

    @Test
    fun `phase goes the nearest way`() {
        assertEquals(0.25, DjEngine.phaseError(10.0, 3.25), 1e-9)
        assertEquals(-0.25, DjEngine.phaseError(10.25, 3.0), 1e-9)
        assertTrue(abs(DjEngine.phaseError(1.9, 7.1)) <= 0.2 + 1e-9)
        assertEquals(0.0, DjEngine.phaseError(4.5, 9.5), 1e-9)
    }

    @Test
    fun `under sync, where the hand left a deck is kept`() {
        // Moved by hand to a tenth of a beat after the grid's place: sync keeps it there.
        val kept = DjEngine.keptOffset(0.0, -0.1)
        assertEquals(0.1, kept, 1e-9)
        assertEquals(0.0, DjEngine.phaseError(5.1 - kept, 2.0), 1e-9)
        // Corrected again, from there; and the nearest way round.
        assertEquals(0.05, DjEngine.keptOffset(kept, 0.05), 1e-9)
        assertEquals(-0.4, DjEngine.keptOffset(0.45, -0.15), 1e-9)
    }

    @Test
    fun `tempo fader`() {
        assertEquals(-1.0, DjEngine.tempoOf(0f), 1e-9)
        assertEquals(0.0, DjEngine.tempoOf(0.5f), 1e-9)
        assertEquals(1.0, DjEngine.tempoOf(1f), 1e-9)
        for (f in listOf(0f, 0.3f, 0.5f, 1f)) assertEquals(f, DjEngine.faderOf(DjEngine.tempoOf(f)), 1e-6f)
    }

    @Test
    fun `a loop plays over and over, a new length keeps its start, and off goes on`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Play)
        deck.send(Deck.Order.Loop(0.0, 24_000.0))
        deck.run(500) // 2.5 s through a loop of half a second
        assertTrue(deck.shownPosition < 24_000)
        assertEquals(0.0, deck.shownLoopStart, 0.0)
        // Shorter: what was past the new end comes back into it.
        deck.send(Deck.Order.Loop(0.0, 6_000.0))
        deck.run(50)
        assertTrue(deck.shownPosition < 6_000)
        deck.send(Deck.Order.LoopOff)
        deck.run(200)
        assertTrue(deck.shownPosition > 24_000)
        assertTrue(deck.shownLoopStart.isNaN())
    }

    @Test
    fun `beat jump moves the track and the loop with it, and a jump out leaves the loop`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Jump(100_000.0, play = false))
        deck.send(Deck.Order.Loop(96_000.0, 120_000.0))
        deck.send(Deck.Order.Move(48_000.0))
        deck.run(1)
        assertEquals(148_000.0, deck.shownPosition, 0.0)
        assertEquals(144_000.0, deck.shownLoopStart, 0.0)
        deck.send(Deck.Order.Jump(10_000.0, play = false))
        deck.run(1)
        assertTrue(deck.shownLoopStart.isNaN())
    }

    @Test
    fun `a roll loops while held and then the track is where it would have been`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Jump(48_000.0, play = true))
        deck.run(50)
        val at = deck.shownPosition
        deck.send(Deck.Order.Roll(at, at + 6_000))
        deck.run(400) // two seconds
        assertTrue(deck.shownRolling)
        assertTrue(deck.shownPosition in at..at + 6_000)
        deck.send(Deck.Order.RollOff)
        deck.run(1)
        assertFalse(deck.shownRolling)
        assertEquals(at + 96_000 + 240, deck.shownPosition, 600.0)
    }

    @Test
    fun `the brake slows the track to a stop, and letting go it carries on from where it would be`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Play)
        deck.run(50)
        val at = deck.shownPosition
        deck.send(Deck.Order.Brake(true))
        deck.run(400)
        assertEquals(0.0, deck.shownSpeed, 0.01)
        assertTrue(deck.shownPosition < at + 96_000 / 2)
        deck.send(Deck.Order.Brake(false))
        deck.run(1)
        assertEquals(at + 96_000 + 240, deck.shownPosition, 600.0)
        assertTrue(deck.shownPlaying)
    }

    @Test
    fun `a quantized jump waits for its beat`() {
        val deck = Deck(48_000)
        deck.send(Deck.Order.Load(Ramp(), 0.0))
        deck.send(Deck.Order.Play)
        deck.send(Deck.Order.JumpAt(24_000.0, 200_000.0))
        deck.run(50) // 12 000 frames: not there yet
        assertTrue(deck.shownPosition < 24_000)
        deck.run(100)
        assertTrue(deck.shownPosition in 200_000.0..230_000.0)
    }

    @Test
    fun `loops start on the beat, or on the quarter for short ones, and hot cues jump on the next`() {
        val grid = Grid(bpm = 120.0, downbeatMs = 100.0) // a beat each 500 ms
        assertEquals(1_100.0, DjEngine.loopStartMs(1_420.0, grid, 4.0, 500.0, quantize = true), 1e-9)
        assertEquals(1_350.0, DjEngine.loopStartMs(1_420.0, grid, 0.25, 500.0, quantize = true), 1e-9)
        assertEquals(1_420.0, DjEngine.loopStartMs(1_420.0, grid, 4.0, 500.0, quantize = false), 1e-9)
        assertEquals(1_420.0, DjEngine.loopStartMs(1_420.0, null, 4.0, 500.0, quantize = true), 1e-9)
        assertEquals(1_600.0, DjEngine.nextBeatMs(grid, 1_420.0), 1e-9)
        // On a beat, the next one.
        assertEquals(2_100.0, DjEngine.nextBeatMs(grid, 1_600.0), 1e-9)
    }

    @Test
    fun `the controller's fader waits to be picked up after the screen moved it`() {
        val pickup = Pickup()
        val volume = DjInput.Control.Volume
        assertTrue(pickup.fromController(volume, 0, 0.2f, current = 0.2f))
        pickup.fromScreen(volume, 0) // the screen put it at 0.8
        assertEquals(0.2f, pickup.ghost(volume, 0))
        assertFalse(pickup.fromController(volume, 0, 0.5f, current = 0.8f))
        assertEquals(0.5f, pickup.ghost(volume, 0))
        // Crossing the screen's value, it counts again.
        assertTrue(pickup.fromController(volume, 0, 0.85f, current = 0.8f))
        assertNull(pickup.ghost(volume, 0))
        // A control the controller never sent waits for nothing.
        pickup.fromScreen(DjInput.Control.High, 1)
        assertNull(pickup.ghost(DjInput.Control.High, 1))
        assertTrue(pickup.fromController(DjInput.Control.High, 1, 0.1f, current = 0.9f))
    }

    @Test
    fun `the effects sound while held, the echo dies away after, and nothing goes wild`() {
        val rate = 48_000
        val fx = ChannelEffects(rate)
        fun rms(seconds: Double, input: (Int) -> Float): Double {
            var sum = 0.0
            val n = (rate * seconds).toInt()
            for (i in 0 until n) {
                fx.process(input(i), input(i))
                assertFalse(fx.outL.isNaN())
                sum += fx.outL * fx.outL
            }
            return sqrt(sum / n)
        }
        val noise = java.util.Random(1)
        val signal = { _: Int -> (noise.nextFloat() - 0.5f) }
        fx.set(0, ColorFx.Filter, 0.5f, rate / 2.0)
        val dry = rms(0.5, signal)
        for (pad in listOf(PadFx.EchoHalf, PadFx.Echo, PadFx.Reverb, PadFx.Flanger, PadFx.Trans, PadFx.Crush)) {
            fx.set(pad.bit, ColorFx.Filter, 0.5f, rate / 2.0)
            val wet = rms(1.0, signal)
            assertTrue("$pad: $wet against $dry", wet in dry * 0.3..dry * 2.5)
            fx.set(0, ColorFx.Filter, 0.5f, rate / 2.0)
            rms(3.0) { 0f }
        }
        // An echo goes on after the pad, and fades.
        fx.set(PadFx.Echo.bit, ColorFx.Filter, 0.5f, rate / 2.0)
        rms(0.5, signal)
        fx.set(0, ColorFx.Filter, 0.5f, rate / 2.0)
        val tail = rms(0.5) { 0f }
        val later = rms(3.0) { 0f }
        assertTrue(tail > dry * 0.05)
        assertTrue(later < tail)
        // The CFX knobs, in the middle, leave it alone; turned, they add.
        for (color in listOf(ColorFx.Echo, ColorFx.Space, ColorFx.Crush)) {
            fx.set(0, color, 0.5f, rate / 2.0)
            rms(3.0) { 0f }
            assertEquals(dry, rms(0.5, signal), dry * 0.05)
            fx.set(0, color, 0.05f, rate / 2.0)
            val turned = rms(1.0, signal)
            assertTrue("$color: $turned", turned in dry * 0.3..dry * 3.0)
        }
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
