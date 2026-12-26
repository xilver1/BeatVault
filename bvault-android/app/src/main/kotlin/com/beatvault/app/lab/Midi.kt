package com.beatvault.app.lab

/**
 * Splits the bytes Android hands over into whole MIDI messages. A packet may carry several,
 * and a SysEx may arrive in pieces, so what is left over waits for the next packet.
 */
class MidiParser {
    private val pending = ArrayList<Byte>()
    private var running = 0
    private var needed = 0

    fun feed(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xFF
            when {
                // Clock and the like may come between the bytes of any other message.
                b >= 0xF8 -> out += byteArrayOf(b.toByte())
                b == 0xF0 -> start(b, Int.MAX_VALUE)
                b == 0xF7 -> {
                    if (pending.firstOrNull() == 0xF0.toByte()) {
                        pending += b.toByte()
                        out += pending.toByteArray()
                    }
                    reset()
                }
                b >= 0x80 -> {
                    start(b, lengthOf(b))
                    if (b < 0xF0) running = b
                    if (needed == 1) emit(out)
                }
                else -> {
                    if (pending.isEmpty()) {
                        // Running status: the data reuses the last status byte.
                        if (running == 0) continue
                        start(running, lengthOf(running))
                    }
                    pending += b.toByte()
                    if (pending.size == needed) emit(out)
                }
            }
        }
        return out
    }

    private fun start(status: Int, length: Int) {
        pending.clear()
        pending += status.toByte()
        needed = length
    }

    private fun emit(out: MutableList<ByteArray>) {
        out += pending.toByteArray()
        reset()
    }

    private fun reset() {
        pending.clear()
        needed = 0
    }

    private fun lengthOf(status: Int): Int = when {
        status < 0xC0 -> 3
        status < 0xE0 -> 2
        status < 0xF0 -> 3
        status == 0xF1 || status == 0xF3 -> 2
        status == 0xF2 -> 3
        else -> 1
    }
}

/**
 * What the DDJ-200 means by each message, from the mapping Mixxx publishes (data, not code):
 * https://github.com/mixxxdj/mixxx/blob/main/res/controllers/Pioneer%20DDJ-200.midi.xml
 */
object Ddj200 {
    /** Asks the controller where every fader and knob is; it answers with one message each. */
    val ASK_POSITIONS = byteArrayOf(
        0xF0.toByte(), 0x00, 0x40, 0x05, 0x00, 0x00, 0x02, 0x0A, 0x00, 0x03, 0x01, 0xF7.toByte(),
    )

    /** The lights that answer to the same message as their button: Play, Cue, Sync, headphones. */
    val DECK_LIGHTS = listOf(0x0B, 0x0C, 0x58, 0x54)

    private val deckNotes = mapOf(0x0B to "Play", 0x0C to "Cue", 0x58 to "Sync", 0x36 to "Plato (toque)", 0x54 to "Cascos", 0x3F to "Shift")
    private val deckControls = mapOf(
        0x00 to "Tempo", 0x13 to "Volumen", 0x07 to "Agudos", 0x0B to "Medios", 0x0F to "Graves",
        0x22 to "Plato (arriba)", 0x21 to "Plato (lado)", 0x29 to "Plato (buscar)",
    )
    private val masterControls = mapOf(0x17 to "Filtro D1", 0x18 to "Filtro D2", 0x1F to "Crossfader")

    /** The relative turns of the platter: 64 is still, above is forwards. */
    fun isPlatter(status: Int, data1: Int) = (status == 0xB0 || status == 0xB1) && data1 in setOf(0x21, 0x22, 0x29)

    /** A short name, such as "Play D1" or "Volumen D2 (fino)", or null when unknown. */
    fun name(message: ByteArray): String? {
        if (message.size < 2) return null
        val status = message[0].toInt() and 0xFF
        val data1 = message[1].toInt() and 0xFF
        return when (status) {
            0x90, 0x91 -> deckNotes[data1]?.let { "$it D${status - 0x8F}" }
            // Seen on the user's unit (2026-12-26): what goes to the headphones, the master or the cue.
            0x96 -> if (data1 == 0x63) "Cascos: master" else null
            0x97, 0x99 -> if (data1 < 8) "Pad ${data1 + 1} D${(status - 0x97) / 2 + 1}" else null
            0x98, 0x9A -> if (data1 < 8) "Shift+Pad ${data1 + 1} D${(status - 0x98) / 2 + 1}" else null
            0xB0, 0xB1 -> control(deckControls, data1, " D${status - 0xAF}")
            0xB6 -> control(masterControls, data1, "")
            else -> null
        }
    }

    /** The second half of a 14-bit control is the same number plus 0x20. */
    private fun control(names: Map<Int, String>, data1: Int, deck: String): String? {
        names[data1]?.let { return "$it$deck" }
        if (data1 < 0x20 || isRelative(data1 - 0x20)) return null
        return names[data1 - 0x20]?.let { "$it$deck (fino)" }
    }

    private fun isRelative(control: Int) = control in setOf(0x21, 0x22, 0x29)
}

/** The bytes as the controller sent them, e.g. "90 0B 7F". */
fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

/** A line for the log: the bytes, what they are and, for a press, its direction. */
fun describe(message: ByteArray): String {
    val hex = message.hex()
    val name = Ddj200.name(message) ?: return hex
    val status = message[0].toInt() and 0xF0
    val value = if (message.size > 2) message[2].toInt() and 0xFF else 0
    val detail = when {
        status == 0x90 -> if (value > 0) "↓" else "↑"
        Ddj200.isPlatter(message[0].toInt() and 0xFF, message[1].toInt() and 0xFF) -> "%+d".format(value - 64)
        else -> "$value"
    }
    return "$hex  $name $detail"
}

/**
 * How often each control speaks and how evenly: the platter decides how smooth a scratch can
 * be. [nowNanos] are the times Android gives each message.
 */
class MidiStats {
    data class Control(val key: String, val count: Int, val lastValue: String, val minGapMs: Double, val meanGapMs: Double, val maxGapMs: Double)

    private class Tally(var count: Int = 0, var last: Long = 0, var gaps: Int = 0, var sum: Double = 0.0, var min: Double = Double.MAX_VALUE, var max: Double = 0.0, var value: String = "")

    private val tallies = LinkedHashMap<String, Tally>()
    private val recent = ArrayDeque<Long>()
    private val coarse = HashMap<Int, Int>()
    var total = 0
        private set

    /** Gaps longer than this are pauses of the hand, not the controller's pace. */
    private val pauseNanos = 250_000_000L

    @Synchronized
    fun add(message: ByteArray, nanos: Long) {
        total++
        recent.addLast(nanos)
        while (recent.isNotEmpty() && nanos - recent.first() > 1_000_000_000L) recent.removeFirst()
        if (message.size < 3) return
        val status = message[0].toInt() and 0xFF
        val data1 = message[1].toInt() and 0xFF
        val data2 = message[2].toInt() and 0xFF
        val key = Ddj200.name(message) ?: "%02X %02X".format(status, data1)
        val tally = tallies.getOrPut(key) { Tally() }
        if (tally.count > 0) {
            val gap = nanos - tally.last
            if (gap in 0..pauseNanos) {
                val ms = gap / 1e6
                tally.gaps++
                tally.sum += ms
                tally.min = minOf(tally.min, ms)
                tally.max = maxOf(tally.max, ms)
            }
        }
        tally.count++
        tally.last = nanos
        tally.value = valueOf(status, data1, data2)
        // Most recent first, for the screen.
        tallies.remove(key)
        tallies[key] = tally
    }

    private fun valueOf(status: Int, data1: Int, data2: Int): String {
        if (status and 0xF0 != 0xB0) return "$data2"
        if (Ddj200.isPlatter(status, data1)) return "%+d".format(data2 - 64)
        val id = (status shl 8) or data1
        if (data1 < 0x20) {
            coarse[id] = data2
            return "$data2"
        }
        val high = coarse[id - 0x20] ?: return "$data2"
        return "${(high shl 7) or data2}/16383"
    }

    /** Messages in the last second, as of [nanos]. */
    @Synchronized
    fun perSecond(nanos: Long): Int = recent.count { nanos - it <= 1_000_000_000L }

    @Synchronized
    fun controls(limit: Int = 12): List<Control> = tallies.entries.reversed().take(limit).map { (key, t) ->
        Control(key, t.count, t.value, if (t.gaps > 0) t.min else 0.0, if (t.gaps > 0) t.sum / t.gaps else 0.0, t.max)
    }

    @Synchronized
    fun clear() {
        tallies.clear()
        recent.clear()
        coarse.clear()
        total = 0
    }
}
