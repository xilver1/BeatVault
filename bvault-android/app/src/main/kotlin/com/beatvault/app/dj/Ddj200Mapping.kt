package com.beatvault.app.dj

/** What a DJ did on the controller or the screen, whichever it was. Decks are 0 and 1. */
sealed interface DjInput {
    data class Play(val deck: Int) : DjInput

    /** The controller's shift, held or let go: the screen shows it. */
    data class Shift(val deck: Int, val down: Boolean) : DjInput

    /** Shift + Sync: the tempo fader's next range, as on Pioneer's. */
    data class TempoRange(val deck: Int) : DjInput

    /** The screen's pitch bend buttons: [direction] is −1 or +1, for as long as they are held. */
    data class Bend(val deck: Int, val direction: Int, val down: Boolean) : DjInput

    /** The screen's key lock switch: on or off for the deck. */
    data class KeyLock(val deck: Int) : DjInput

    /** A finger moving the waveform, held with [Touch]: seconds of the track, forward positive. */
    data class Drag(val deck: Int, val seconds: Double) : DjInput
    data class Cue(val deck: Int, val down: Boolean) : DjInput

    /** Shift + Cue: back to the start of the track. */
    data class ToStart(val deck: Int) : DjInput
    data class Sync(val deck: Int) : DjInput
    data class Pad(val deck: Int, val pad: Int, val shift: Boolean, val down: Boolean) : DjInput
    data class Touch(val deck: Int, val down: Boolean) : DjInput

    /** The top of the platter turned while held, in steps. */
    data class Scratch(val deck: Int, val ticks: Int) : DjInput

    /** The side of the platter, or the top while untouched: bends the tempo for a moment. */
    data class Nudge(val deck: Int, val ticks: Int) : DjInput

    /** Shift + platter: goes through the track quickly. */
    data class Search(val deck: Int, val ticks: Int) : DjInput
    data class HeadphonesCue(val deck: Int) : DjInput
    data object HeadphonesMaster : DjInput

    /** A fader or knob, 0..1. */
    data class Level(val control: Control, val deck: Int, val value: Float) : DjInput

    enum class Control { Tempo, Volume, High, Mid, Low, Filter, Crossfader }
}

/**
 * The DDJ-200's messages, as in the map Mixxx has for it (taken as data) and as they
 * were seen in E4 on 2026-12-26: every fader and knob comes in two halves of 7 bits.
 * Remembers the shift buttons and the coarse half of each control.
 */
class Ddj200Mapping {
    private val shift = booleanArrayOf(false, false)
    private val touched = booleanArrayOf(false, false)
    private val coarse = HashMap<Int, Int>()

    fun read(message: ByteArray): DjInput? {
        if (message.size < 3) return null
        val status = message[0].toInt() and 0xFF
        val data1 = message[1].toInt() and 0xFF
        val data2 = message[2].toInt() and 0xFF
        val kind = status and 0xF0
        val channel = status and 0x0F
        val down = kind == NOTE_ON && data2 > 0
        return when {
            (kind == NOTE_ON || kind == NOTE_OFF) && channel <= 1 -> deckButton(channel, data1, down)
            (kind == NOTE_ON || kind == NOTE_OFF) && channel in PAD_CHANNELS -> {
                val deck = if (channel <= 8) 0 else 1
                val shifted = channel == 8 || channel == 10
                if (data1 in 0..7) DjInput.Pad(deck, data1, shifted, down) else null
            }
            kind == NOTE_ON && channel == 6 && data1 == 0x63 -> if (down) DjInput.HeadphonesMaster else null
            kind == CONTROL && channel <= 1 -> deckControl(channel, data1, data2)
            kind == CONTROL && channel == 6 -> mixerControl(data1, data2)
            else -> null
        }
    }

    private fun deckButton(deck: Int, note: Int, down: Boolean): DjInput? = when (note) {
        SHIFT -> {
            shift[deck] = down
            DjInput.Shift(deck, down)
        }
        PLAY -> if (down) DjInput.Play(deck) else null
        CUE -> if (shift[deck]) (if (down) DjInput.ToStart(deck) else null) else DjInput.Cue(deck, down)
        SYNC -> if (!down) null else if (shift[deck]) DjInput.TempoRange(deck) else DjInput.Sync(deck)
        TOUCH -> {
            touched[deck] = down
            DjInput.Touch(deck, down)
        }
        HEADPHONES -> if (down) DjInput.HeadphonesCue(deck) else null
        else -> null
    }

    private fun deckControl(deck: Int, cc: Int, value: Int): DjInput? {
        val ticks = value - 64
        return when (cc) {
            PLATTER_TOP -> if (touched[deck]) DjInput.Scratch(deck, ticks) else DjInput.Nudge(deck, ticks)
            PLATTER_SIDE -> DjInput.Nudge(deck, ticks)
            PLATTER_SHIFT -> DjInput.Search(deck, ticks)
            else -> level(deck, cc, value, deckLevels)
        }
    }

    private fun mixerControl(cc: Int, value: Int): DjInput? = level(6, cc, value, mixerLevels)

    /** A coarse half sets the value at once; the fine half, after it, refines it. */
    private fun level(channel: Int, cc: Int, value: Int, levels: Map<Int, Pair<DjInput.Control, Int>>): DjInput? {
        val isFine = cc >= FINE
        val base = if (isFine) cc - FINE else cc
        val (control, deck) = levels[base] ?: return null
        val key = channel * 128 + base
        val raw = if (isFine) {
            ((coarse[key] ?: return null) shl 7) or value
        } else {
            coarse[key] = value
            value shl 7
        }
        return DjInput.Level(control, if (channel == 6) deck else channel, raw / 16_383f)
    }

    private val deckLevels = mapOf(
        0x00 to (DjInput.Control.Tempo to -1),
        0x13 to (DjInput.Control.Volume to -1),
        0x07 to (DjInput.Control.High to -1),
        0x0B to (DjInput.Control.Mid to -1),
        0x0F to (DjInput.Control.Low to -1),
    )
    private val mixerLevels = mapOf(
        0x17 to (DjInput.Control.Filter to 0),
        0x18 to (DjInput.Control.Filter to 1),
        0x1F to (DjInput.Control.Crossfader to -1),
    )

    /** The lights, which are lit by sending the message of their button. */
    object Lights {
        fun play(deck: Int, on: Boolean) = note(deck, PLAY, on)
        fun cue(deck: Int, on: Boolean) = note(deck, CUE, on)
        fun sync(deck: Int, on: Boolean) = note(deck, SYNC, on)
        fun headphones(deck: Int, on: Boolean) = note(deck, HEADPHONES, on)
        fun pad(deck: Int, pad: Int, on: Boolean) = byteArrayOf((NOTE_ON or if (deck == 0) 7 else 9).toByte(), pad.toByte(), if (on) 0x7F else 0)
        private fun note(deck: Int, note: Int, on: Boolean) = byteArrayOf((NOTE_ON or deck).toByte(), note.toByte(), if (on) 0x7F else 0)
    }

    companion object {
        const val NOTE_OFF = 0x80
        const val NOTE_ON = 0x90
        const val CONTROL = 0xB0
        const val PLAY = 0x0B
        const val CUE = 0x0C
        const val SYNC = 0x58
        const val TOUCH = 0x36
        const val HEADPHONES = 0x54
        const val SHIFT = 0x3F
        const val PLATTER_TOP = 0x22
        const val PLATTER_SIDE = 0x21
        const val PLATTER_SHIFT = 0x29
        const val FINE = 0x20
        private val PAD_CHANNELS = 7..10
    }
}
