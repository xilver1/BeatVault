package com.beatvault.app.dj

import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A key: its tonic, 0 for C to 11 for B, and whether it is minor. */
data class MusicalKey(val tonic: Int, val minor: Boolean) {
    /** As rekordbox shows it: Am, F#. */
    val name: String get() = NAMES[tonic] + if (minor) "m" else ""

    /** The Camelot wheel's: 8A for A minor, 8B for C major. */
    val camelot: String get() = "${camelotNumber}${if (minor) "A" else "B"}"

    private val camelotNumber: Int get() {
        val major = if (minor) (tonic + 3) % 12 else tonic
        return (7 * major % 12 + 7) % 12 + 1
    }

    /** The same key [semitones] up: what a deck sounds in played faster without key lock. */
    fun shifted(semitones: Int): MusicalKey = copy(tonic = Math.floorMod(tonic + semitones, 12))

    /**
     * Mixes well with [other], by the Camelot wheel: the same key, one step round, or its
     * relative major or minor.
     */
    fun fits(other: MusicalKey): Boolean {
        val diff = Math.floorMod(camelotNumber - other.camelotNumber, 12)
        return if (minor == other.minor) diff == 0 || diff == 1 || diff == 11 else diff == 0
    }

    companion object {
        private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        private val FLATS = mapOf("DB" to 1, "EB" to 3, "GB" to 6, "AB" to 8, "BB" to 10)

        /** From the notations taggers write: Am, G#m, Ebm, 8A (Camelot), 1m or 1d (Open Key). */
        fun parse(text: String): MusicalKey? {
            val t = text.trim().uppercase().replace("MIN", "M").replace("MAJ", "").replace(" ", "")
            Regex("^(\\d{1,2})([AB])$").matchEntire(t)?.let { m ->
                val n = m.groupValues[1].toInt()
                if (n !in 1..12) return null
                return fromCamelot(n, m.groupValues[2] == "A")
            }
            Regex("^(\\d{1,2})([MD])$").matchEntire(t)?.let { m ->
                val n = m.groupValues[1].toInt()
                if (n !in 1..12) return null
                // Open Key 1 is Camelot 8.
                return fromCamelot((n + 6) % 12 + 1, m.groupValues[2] == "M")
            }
            Regex("^([A-G])([#B]?)(M?)$").matchEntire(t)?.let { m ->
                val note = m.groupValues[1] + m.groupValues[2]
                val tonic = FLATS[note] ?: NAMES.indexOf(note).takeIf { it >= 0 } ?: return null
                return MusicalKey(tonic, m.groupValues[3] == "M")
            }
            return null
        }

        private fun fromCamelot(number: Int, minor: Boolean): MusicalKey =
            (0..11).map { MusicalKey(it, minor) }.first { it.camelotNumber == number }
    }
}

/**
 * A track's key, from its sound: how much of each of the twelve notes there is over the whole
 * track (a chromagram), each note against what is around it so that drums count for little,
 * and that against Temperley's key profiles. The track as one mono signal at some 11 kHz is
 * enough: keys live below 2 kHz.
 */
object KeyDetector {
    /** A rate near this is all it needs. */
    const val RATE = 11_025

    /** The key of [mono], at [rate]; null if it is too short or silent. */
    fun detect(mono: FloatArray, rate: Int, size: Int = mono.size): MusicalKey? {
        val n = Integer.highestOneBit((rate * FRAME_S).toInt())
        if (size < n) return null
        val window = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val bins = Bins(n, rate)
        val chroma = DoubleArray(12)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val frame = DoubleArray(12)
        val semis = DoubleArray(128)
        val clean = DoubleArray(128)
        val count = (size - n) / n + 1
        val step = maxOf(1, count / MAX_FRAMES)
        var used = 0
        var f = 0
        while (f < count) {
            val start = f * n
            for (i in 0 until n) {
                re[i] = mono[start + i] * window[i]
                im[i] = 0.0
            }
            fft(re, im)
            frame.fill(0.0)
            // Each semitone: the strongest bin near its centre, as the sound's own amplitude.
            semis.fill(0.0)
            for (b in bins.indices) {
                val k = bins.bin[b]
                val magnitude = sqrt(re[k] * re[k] + im[k] * im[k]) * 4 / n * bins.weight[b]
                val p = bins.midi[b]
                if (magnitude > semis[p]) semis[p] = magnitude
            }
            for (p in semis.indices) semis[p] = ln(1 + COMPRESSION * semis[p])
            // Notes stand out of what is around them; drums are everywhere at once.
            for (p in semis.indices) {
                var sum = 0.0
                var count2 = 0
                for (q in (p - WHITEN_SEMIS)..(p + WHITEN_SEMIS)) {
                    if (q < 0 || q > 127) continue
                    sum += semis[q]
                    count2++
                }
                clean[p] = (semis[p] - sum / count2).coerceAtLeast(0.0)
            }
            // A note's octave above is taken as its own.
            for (p in LOW_MIDI..HIGH_MIDI) {
                var salience = 0.0
                var gain = 1.0
                for (h in 0 until HARMONICS) {
                    val q = p + HARMONIC_SEMIS[h]
                    if (q <= 127) salience += gain * clean[q]
                    gain *= HARMONIC_DECAY
                }
                frame[p % 12] += salience
            }
            val sum = frame.sum()
            if (sum > SILENCE) {
                // Each moment counts the same, loud or quiet.
                for (pc in 0 until 12) chroma[pc] += frame[pc] / sum
                used++
            }
            f += step
        }
        if (used == 0) return null
        var best: MusicalKey? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (minor in listOf(false, true)) {
            val profile = if (minor) MINOR else MAJOR
            for (tonic in 0 until 12) {
                val score = correlation(chroma) { pc -> profile[Math.floorMod(pc - tonic, 12)] }
                if (score > bestScore) {
                    bestScore = score
                    best = MusicalKey(tonic, minor)
                }
            }
        }
        return best
    }

    /** [samples], both sides together, at about [RATE]: the average of each few frames. */
    fun monoOf(samples: Samples, from: Long, length: Long): Pair<FloatArray, Int> {
        val factor = maxOf(1, (samples.rate.toDouble() / RATE).roundToInt())
        val out = FloatArray(((length - from) / factor).toInt().coerceAtLeast(0))
        for (i in out.indices) {
            var sum = 0f
            val start = from + i.toLong() * factor
            for (j in 0 until factor) {
                val l = samples.at(start + j, 0)
                val r = samples.at(start + j, 1)
                if (!l.isNaN()) sum += l + r
            }
            out[i] = sum / (2 * factor)
        }
        return out to samples.rate / factor
    }

    /** Which FFT bins count, each one's note and how much: near a note's centre, fully. */
    private class Bins(n: Int, rate: Int) {
        val bin: IntArray
        val pitchClass: IntArray
        val weight: DoubleArray
        val midi: IntArray
        val indices: IntRange get() = bin.indices

        init {
            val from = (LOWEST_HZ * n / rate).toInt().coerceAtLeast(1)
            val to = (n / 2 - 1).coerceAtMost((HIGHEST_HZ * n / rate).toInt())
            val k = (from..to).toList()
            bin = k.toIntArray()
            pitchClass = IntArray(k.size)
            weight = DoubleArray(k.size)
            midi = IntArray(k.size)
            for ((i, b) in k.withIndex()) {
                val hz = b.toDouble() * rate / n
                val note = 69 + 12 * ln(hz / 440) / ln(2.0)
                val nearest = note.roundToInt()
                val off = note - nearest
                pitchClass[i] = Math.floorMod(nearest, 12)
                weight[i] = cos(PI * off).let { it * it }
                midi[i] = nearest.coerceIn(0, 127)
            }
        }
    }

    private inline fun correlation(chroma: DoubleArray, profile: (Int) -> Double): Double {
        val mc = chroma.average()
        var mp = 0.0
        for (pc in 0 until 12) mp += profile(pc)
        mp /= 12
        var num = 0.0
        var dc = 0.0
        var dp = 0.0
        for (pc in 0 until 12) {
            val c = chroma[pc] - mc
            val p = profile(pc) - mp
            num += c * p
            dc += c * c
            dp += p * p
        }
        return if (dc == 0.0 || dp == 0.0) 0.0 else num / sqrt(dc * dp)
    }

    /** In place, radix 2; [re] and [im] a power of two long. */
    internal fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wr = cos(angle)
            val wi = sin(angle)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k + len / 2] = re[i + k] - ar
                    im[i + k + len / 2] = im[i + k] - ai
                    re[i + k] += ar
                    im[i + k] += ai
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /**
     * Temperley's key profiles, from the Kostka–Payne corpus, from C. Against Krumhansl–
     * Kessler's, measured on tracks with keys from other DJ software (KeyEvalTest), they win.
     */
    private val MAJOR = doubleArrayOf(0.748, 0.060, 0.488, 0.082, 0.670, 0.460, 0.096, 0.715, 0.104, 0.366, 0.057, 0.400)
    private val MINOR = doubleArrayOf(0.712, 0.084, 0.474, 0.618, 0.049, 0.460, 0.105, 0.747, 0.404, 0.067, 0.133, 0.330)

    // All of these were chosen by measuring (KeyEvalTest): around them it is all much the same.
    private const val LOW_MIDI = 36 // C2
    private const val HIGH_MIDI = 96 // C7
    private const val HARMONICS = 2
    private const val WHITEN_SEMIS = 6
    private const val HARMONIC_DECAY = 0.8
    private val HARMONIC_SEMIS = intArrayOf(0, 12)

    private const val FRAME_S = 0.75
    private const val MAX_FRAMES = 400
    private const val LOWEST_HZ = 30.0
    private const val HIGHEST_HZ = 6_000.0
    private const val COMPRESSION = 100.0
    private const val SILENCE = 1e-6
}

/**
 * The key a deck sounds in: without key lock, a faster track is higher, a semitone in some
 * 6 %. With it, the record's own.
 */
fun MusicalKey.heard(pitch: Double, keyLock: Boolean): MusicalKey =
    if (keyLock || pitch <= -1) this else shifted((12 * ln(1 + pitch) / ln(2.0)).roundToInt())

/** The keys found on this phone, by the track's hash: a line each, so it stays small. */
class KeyCache(private val file: File) {
    private var loaded: MutableMap<String, MusicalKey>? = null

    @Synchronized
    fun get(hash: String): MusicalKey? = all()[hash]

    @Synchronized
    fun put(hash: String, key: MusicalKey) {
        if (all().put(hash, key) == key) return
        file.parentFile?.mkdirs()
        file.appendText("$hash\t${key.camelot}\n")
    }

    private fun all(): MutableMap<String, MusicalKey> = loaded ?: HashMap<String, MusicalKey>().also { map ->
        if (file.exists()) {
            for (line in file.readLines()) {
                val parts = line.split('\t')
                if (parts.size == 2) MusicalKey.parse(parts[1])?.let { map[parts[0]] = it }
            }
        }
        loaded = map
    }
}
