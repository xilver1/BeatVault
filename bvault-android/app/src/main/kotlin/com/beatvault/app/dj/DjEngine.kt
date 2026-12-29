package com.beatvault.app.dj

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.beatvault.app.lab.Ddj200
import com.beatvault.app.lab.LabLog
import com.beatvault.app.lab.MidiWatch
import com.beatvault.app.lab.describe
import com.beatvault.app.marks.MarksSender
import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.playback.TrackAudio
import com.beatvault.core.library.Track
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.MarksRepository
import com.beatvault.core.marks.TrackMarks
import com.beatvault.core.player.Waveform
import com.beatvault.core.player.Waveforms
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** What the eight pads of a deck do, chosen on the screen, as in rekordbox with the DDJ-200. */
enum class PadMode { HotCue, Loop, Jump, Fx }

/**
 * The DJ mode's two decks, its mixer and its controller, alive while the mode is open:
 * [start] when it opens, [stop] when it closes. Whatever the controller or the screen does
 * comes through [onInput] and [set]; with no controller, the screen is the whole of it.
 */
@Singleton
class DjEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val audio: TrackAudio,
    private val waveforms: Waveforms,
    private val marksRepository: MarksRepository,
    private val sender: MarksSender,
    private val player: MusicPlayer,
    private val log: LabLog,
) {
    data class DeckInfo(
        val track: Track? = null,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val waveform: Waveform? = null,
        val marks: TrackMarks? = null,
        /** Its key, found on the phone from its sound; null until then. */
        val key: MusicalKey? = null,
    )

    data class State(
        val running: Boolean = false,
        val decks: List<DeckInfo> = listOf(DeckInfo(), DeckInfo()),
        /** The controller's name, null if there is none. */
        val controller: String? = null,
        /** Where the sound goes, as Android names it. */
        val output: String? = null,
        val usbOutput: Boolean = false,
        val routing: Routing = Routing.Stereo,
        val message: Message? = null,
        val padModes: List<PadMode> = listOf(PadMode.HotCue, PadMode.HotCue),
        /** Hot cues and loops wait for the beat; set ones, on it. */
        val quantize: Boolean = true,
        val colorFx: ColorFx = ColorFx.Filter,
        /** Each deck's key lock: its tempo changes without its pitch. */
        val keyLock: List<Boolean> = listOf(true, true),
        /** Recording the session since this moment (ms since the epoch); null when not. */
        val recordingSince: Long? = null,
        /** The last session kept, for the message that says where. */
        val saved: SessionRecorder.Saved? = null,
    )

    enum class Message { DeckPlaying, LoadFailed, SyncNoGrid, SyncOutOfRange, NoGrid, RecordingSaved, RecordingFailed }

    /** What moves all the time, read when it is drawn. */
    data class Live(
        val timeMs: Double,
        val durationMs: Double,
        val playing: Boolean,
        val atCue: Boolean,
        val cueMs: Double,
        /** How much faster than the record: 0.05 is +5 %. */
        val pitch: Double,
        /** The tempo fader's reach either way, 0.1 for ±10 %. */
        val range: Double,
        /** At the tempo it plays now; null without a grid. */
        val bpm: Double?,
        val synced: Boolean,
        val decoded: Float,
        val headphones: Boolean,
        /** The loop playing, in the marks' milliseconds; null if none. */
        val loop: ClosedFloatingPointRange<Double>? = null,
        /** Beats of the loop started from the pads. */
        val loopBeats: Double? = null,
        val rolling: Boolean = false,
        /** The pads held now, by the screen or the controller, as bits. */
        val held: Int = 0,
        /** The controller's shift is held. */
        val shift: Boolean = false,
        /** How far off the other's beats sync keeps this deck, set by ear with ‹ › or the platter. */
        val offsetMs: Double = 0.0,
        /** How far this deck's beats are ahead of the other's, in ms as heard; null without both grids. */
        val phaseMs: Double? = null,
    )

    private val manager = context.getSystemService(AudioManager::class.java)
    val rate = DjOutput.rateOf(manager)
    private val burst = DjOutput.burstOf(manager)
    private val decks = Array(2) { Deck(rate) }
    val controls = MixerControls()
    private val mixer = Mixer(rate, controls)
    private val recorder = SessionRecorder(context, rate, log)
    private val output = DjOutput(manager, log, rate, burst, decks, mixer, recorder)
    private val mapping = Ddj200Mapping()
    private val main = Handler(Looper.getMainLooper())
    private val midi = MidiWatch(context, log, onOpened = ::onControllerOpened, onMessage = { message, _ -> onMidi(message) })

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var scope: CoroutineScope? = null
    private val tracks = arrayOfNulls<DecodedTrack>(2)
    private val loads = arrayOfNulls<Job>(2)
    private val synced = BooleanArray(2)
    private val ranges = intArrayOf(DEFAULT_RANGE, DEFAULT_RANGE)
    private val loopBeats = doubleArrayOf(Double.NaN, Double.NaN)
    private val held = IntArray(2)
    private val shifted = BooleanArray(2)
    private val dragged = DoubleArray(2)

    /** Beats sync keeps a deck off the other's grid: what the ear found when a grid is out. */
    private val offset = DoubleArray(2)
    /** A synced deck is being moved by hand; what it moved is kept once it settles. */
    private val adjusting = BooleanArray(2)
    private val adjustedAt = LongArray(2)

    /** Where the controller's faders are, and which wait to be picked up. */
    val pickup = Pickup()
    private val cache = File(context.cacheDir, "dj")
    private val keys = KeyCache(File(context.filesDir, "dj-keys.tsv"))

    private val outputs = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = route()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = route()
    }

    fun start() {
        if (scope != null) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { this.scope = it }
        log.begin()
        log.add("pinchar", "empieza")
        // Two players at once would be one too many.
        player.setPlaying(false)
        output.start(usbOutput())
        manager.registerAudioDeviceCallback(outputs, main)
        midi.start()
        DjService.start(context)
        _state.update { it.copy(running = true) }
        for (d in 0..1) decks[d].keyLock = _state.value.keyLock[d]
        route()
        scope.launch { follow() }
        // The controller is opened and written to from the main thread.
        scope.launch(Dispatchers.Main) { lights() }
        scope.launch {
            while (isActive) {
                val name = midi.names().firstOrNull()
                val to = output.info.routedTo
                if (name == null) pickup.forget()
                _state.update { if (it.controller == name && it.output == to) it else it.copy(controller = name, output = to) }
                delay(500)
            }
        }
    }

    fun stop() {
        val scope = scope ?: return
        this.scope = null
        // A session being recorded is kept: finished away from the main thread, which waits for nobody.
        if (recorder.recording) Thread({ recorder.stop() }, "bv-dj-record-stop").start()
        sendAll(lightsOff())
        scope.cancel()
        midi.stop()
        manager.unregisterAudioDeviceCallback(outputs)
        output.stop()
        for (d in 0..1) {
            decks[d].send(Deck.Order.Unload)
            tracks[d]?.close()
            tracks[d] = null
            synced[d] = false
            held[d] = 0
            controls.padFx[d] = 0
        }
        lit.clear()
        pickup.forget()
        DjService.stop(context)
        val before = _state.value
        _state.value = State(routing = before.routing, padModes = before.padModes, quantize = before.quantize, colorFx = before.colorFx, keyLock = before.keyLock)
        log.add("pinchar", "fin")
        log.end()
    }

    // ---- recording

    /** Starts recording the master, or stops and keeps it in Music/BeatVault. */
    fun toggleRecording() {
        val scope = scope ?: return
        if (recorder.recording) {
            _state.update { it.copy(recordingSince = null) }
            scope.launch(Dispatchers.IO) {
                val saved = recorder.stop()
                _state.update { it.copy(saved = saved, message = if (saved != null) Message.RecordingSaved else Message.RecordingFailed) }
            }
            return
        }
        if (recorder.start()) {
            _state.update { it.copy(recordingSince = System.currentTimeMillis()) }
        } else {
            _state.update { it.copy(message = Message.RecordingFailed) }
        }
    }

    // ---- loading

    fun load(deck: Int, track: Track) {
        val scope = scope ?: return
        if (decks[deck].shownPlaying) {
            _state.update { it.copy(message = Message.DeckPlaying) }
            return
        }
        loads[deck]?.cancel()
        synced[deck] = false
        loopBeats[deck] = Double.NaN
        // What the ear set was between these two tracks.
        offset.fill(0.0)
        adjusting.fill(false)
        setDeck(deck) { DeckInfo(track = track, loading = true) }
        log.add("pinchar", "carga en ${deckName(deck)}: ${track.title ?: track.hash}")
        loads[deck] = scope.launch {
            val served = async {
                val wave = runCatching { waveforms.waveform(track.hash) }
                    .onFailure { log.add("pinchar", "onda de ${deckName(deck)}: error $it") }
                    .getOrNull()
                log.add("pinchar", "onda del servidor para ${deckName(deck)}: ${wave?.let { "${it.size} columnas" } ?: "ninguna"} (análisis ${track.status})")
                if (wave != null) setDeck(deck) { if (it.track == track) it.copy(waveform = wave) else it }
                wave
            }
            launch {
                val refreshed = runCatching { marksRepository.refresh(track.hash) }
                log.add("pinchar", "marcas de ${deckName(deck)}: ${refreshed.getOrNull() ?: refreshed.exceptionOrNull()}")
            }
            launch {
                marksRepository.marks(track.hash).collect { m -> setDeck(deck) { if (it.track == track) it.copy(marks = m) else it } }
            }
            val opened = runCatching { withContext(Dispatchers.IO) { DecodedTrack.open(cache, track.hash, audio) } }
            val decoded = opened.getOrElse {
                log.add("pinchar", "no se pudo abrir ${track.hash}: $it")
                setDeck(deck) { it.copy(loading = false, failed = true) }
                _state.update { it.copy(message = Message.LoadFailed) }
                return@launch
            }
            tracks[deck]?.close()
            tracks[deck] = decoded
            decks[deck].send(Deck.Order.Load(decoded, decoded.playerStart.toDouble()))
            setDeck(deck) { it.copy(loading = false) }
            launch { findKey(deck, track, decoded) }
            if (served.await() == null) drawWave(deck, track, decoded)
        }
    }

    /** The track's key: from the phone's own list, or from the sound once it is all decoded. */
    private suspend fun findKey(deck: Int, track: Track, decoded: DecodedTrack) {
        val known = withContext(Dispatchers.IO) { keys.get(track.hash) }
        val key = known ?: run {
            while (!decoded.complete) {
                if (decoded.failure != null) return
                delay(WAVE_POLL_MS)
            }
            val started = System.currentTimeMillis()
            val found = withContext(Dispatchers.Default) {
                val (mono, rate) = KeyDetector.monoOf(decoded, decoded.playerStart.toLong(), decoded.length)
                KeyDetector.detect(mono, rate)
            } ?: return
            withContext(Dispatchers.IO) { keys.put(track.hash, found) }
            log.add("pinchar", "tonalidad de ${deckName(deck)}: ${found.name} (${found.camelot}) en ${System.currentTimeMillis() - started} ms")
            found
        }
        setDeck(deck) { if (it.track == track) it.copy(key = key) else it }
    }

    /** The waveform from the sound itself, as it is decoded: shown every few seconds of it. */
    private suspend fun drawWave(deck: Int, track: Track, decoded: DecodedTrack) {
        val wave = LocalWaveform(decoded.rate)
        // The marks' time 0, as the server's waveform.
        var next = decoded.playerStart.toLong()
        var shown = 0
        while (true) {
            val complete = decoded.complete
            val until = minOf(decoded.ready.toLong() * com.beatvault.app.playback.Pcm.CHUNK, decoded.length)
            if (until > next) {
                wave.add(decoded, next, until - next)
                next = until
            }
            if (complete || wave.size - shown >= SHOW_WAVE_EVERY) {
                shown = wave.size
                val drawn = wave.waveform()
                setDeck(deck) { if (it.track == track) it.copy(waveform = drawn) else it }
            }
            if (complete || decoded.failure != null) break
            delay(WAVE_POLL_MS)
        }
        log.add("pinchar", "onda de ${deckName(deck)} hecha en el móvil: ${wave.size} columnas")
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    private fun setDeck(deck: Int, change: (DeckInfo) -> DeckInfo) = _state.update { s ->
        s.copy(decks = s.decks.mapIndexed { i, info -> if (i == deck) change(info) else info })
    }

    // ---- what is played

    fun live(deck: Int): Live {
        val d = decks[deck]
        val track = tracks[deck]
        val info = _state.value.decks[deck]
        val grid = info.marks?.grid
        val duration = when {
            track != null && track.length != Long.MAX_VALUE -> (track.length - track.playerStart) * 1000.0 / track.rate
            else -> (info.track?.durationSecs ?: 0.0) * 1000
        }
        val loopStart = d.shownLoopStart
        return Live(
            timeMs = timeOf(deck, d.shownPosition),
            durationMs = duration,
            playing = d.shownPlaying,
            atCue = d.atCue,
            cueMs = timeOf(deck, d.shownCue),
            pitch = d.pitch,
            range = rangeOf(deck),
            bpm = grid?.let { it.bpm * (1 + d.pitch) },
            synced = synced[deck],
            decoded = track?.progress(info.track?.durationSecs) ?: 0f,
            headphones = controls.cue[deck],
            offsetMs = if (synced[deck]) offset[deck] * (grid?.beatMs ?: 0.0) else 0.0,
            phaseMs = phaseErrorOf(deck)?.let { -it * grid!!.beatMs / (1 + d.pitch) },
            loop = if (loopStart.isNaN()) null else timeOf(deck, loopStart)..timeOf(deck, d.shownLoopEnd),
            loopBeats = loopBeats[deck].takeUnless { it.isNaN() || loopStart.isNaN() || d.shownRolling },
            rolling = d.shownRolling,
            held = held[deck],
            shift = shifted[deck],
        )
    }

    private fun rangeOf(deck: Int) = TEMPO_RANGES[ranges[deck]]

    /** Marks' time of a frame of the deck's track. */
    private fun timeOf(deck: Int, frame: Double): Double {
        val track = tracks[deck] ?: return 0.0
        return (frame - track.playerStart) * 1000 / track.rate
    }

    private fun frameOf(deck: Int, timeMs: Double): Double? {
        val track = tracks[deck] ?: return null
        return timeMs * track.rate / 1000 + track.playerStart
    }

    fun seek(deck: Int, timeMs: Double) {
        val frame = frameOf(deck, timeMs.coerceAtLeast(0.0)) ?: return
        decks[deck].send(Deck.Order.Jump(frame, decks[deck].shownPlaying))
    }

    fun onInput(input: DjInput) {
        when (input) {
            is DjInput.Play -> if (tracks[input.deck] != null) decks[input.deck].send(Deck.Order.Play)
            is DjInput.Cue -> if (tracks[input.deck] != null) decks[input.deck].send(if (input.down) Deck.Order.CueDown else Deck.Order.CueUp)
            is DjInput.ToStart -> tracks[input.deck]?.let { decks[input.deck].send(Deck.Order.Jump(it.playerStart.toDouble(), play = false)) }
            is DjInput.Sync -> toggleSync(input.deck)
            is DjInput.Shift -> shifted[input.deck] = input.down
            is DjInput.TempoRange -> nextRange(input.deck)
            is DjInput.Pad -> pad(input.deck, input.pad, input.shift, input.down)
            is DjInput.Touch -> {
                decks[input.deck].touched = input.down
                dragged[input.deck] = 0.0
            }
            is DjInput.Scratch -> decks[input.deck].scratch(input.ticks)
            is DjInput.Drag -> {
                // As the platter's steps, keeping what doesn't make a whole one for the next.
                val ticks = dragged[input.deck] + input.seconds * Deck.REVS_PER_S * decks[input.deck].ticksPerRev
                val whole = ticks.toInt()
                dragged[input.deck] = ticks - whole
                if (whole != 0) decks[input.deck].scratch(whole)
            }
            is DjInput.Nudge -> {
                adjust(input.deck)
                decks[input.deck].nudge(input.ticks)
            }
            is DjInput.Bend -> {
                adjust(input.deck)
                decks[input.deck].held = if (input.down) input.direction * Deck.HELD_BEND else 0.0
            }
            is DjInput.KeyLock -> {
                val on = !_state.value.keyLock[input.deck]
                decks[input.deck].keyLock = on
                _state.update { s -> s.copy(keyLock = s.keyLock.mapIndexed { i, was -> if (i == input.deck) on else was }) }
            }
            is DjInput.Search -> {
                val track = tracks[input.deck] ?: return
                val to = decks[input.deck].shownPosition + input.ticks * track.rate * SEARCH_S_PER_TICK
                decks[input.deck].send(Deck.Order.Jump(to.coerceAtLeast(0.0), decks[input.deck].shownPlaying))
            }
            is DjInput.HeadphonesCue -> {
                controls.cue[input.deck] = !controls.cue[input.deck]
                controls.changed()
            }
            DjInput.HeadphonesMaster -> controls.headphonesMaster = !controls.headphonesMaster
            is DjInput.Level -> set(input.control, input.deck, input.value, fromController = true)
        }
    }

    /**
     * A fader or knob, 0..1, from the controller or the screen. Once the screen has moved
     * one, the controller's only counts again when it gets to where the screen left it.
     */
    fun set(control: DjInput.Control, deck: Int, value: Float, fromController: Boolean = false) {
        if (fromController) {
            if (!pickup.fromController(control, deck, value, levelOf(control, deck))) return
        } else if (_state.value.controller != null) {
            pickup.fromScreen(control, deck)
        }
        when (control) {
            DjInput.Control.Tempo -> {
                if (synced[deck]) return
                decks[deck].pitch = tempoOf(value) * rangeOf(deck)
            }
            DjInput.Control.Volume -> controls.volume[deck] = value
            DjInput.Control.High -> controls.high[deck] = value
            DjInput.Control.Mid -> controls.mid[deck] = value
            DjInput.Control.Low -> controls.low[deck] = value
            DjInput.Control.Filter -> controls.filter[deck] = value
            DjInput.Control.Crossfader -> controls.crossfader = value
        }
        controls.changed()
    }

    /** Where a control is now, as its fader or knob would be. */
    fun levelOf(control: DjInput.Control, deck: Int): Float = when (control) {
        DjInput.Control.Tempo -> faderOf(decks[deck].pitch / rangeOf(deck))
        DjInput.Control.Volume -> controls.volume[deck]
        DjInput.Control.High -> controls.high[deck]
        DjInput.Control.Mid -> controls.mid[deck]
        DjInput.Control.Low -> controls.low[deck]
        DjInput.Control.Filter -> controls.filter[deck]
        DjInput.Control.Crossfader -> controls.crossfader
    }

    fun setRouting(routing: Routing) {
        controls.routing = routing
        _state.update { it.copy(routing = routing) }
        log.add("pinchar", "salida: $routing")
    }

    fun setPadMode(deck: Int, mode: PadMode) {
        releasePads(deck)
        _state.update { s -> s.copy(padModes = s.padModes.mapIndexed { i, m -> if (i == deck) mode else m }) }
    }

    fun setQuantize(on: Boolean) = _state.update { it.copy(quantize = on) }

    fun setColorFx(fx: ColorFx) {
        controls.colorFx = fx
        _state.update { it.copy(colorFx = fx) }
    }

    /** The tempo fader's next range; the tempo stays, and the fader is picked up where it is. */
    private fun nextRange(deck: Int) {
        ranges[deck] = (ranges[deck] + 1) % TEMPO_RANGES.size
        val range = rangeOf(deck)
        decks[deck].pitch = decks[deck].pitch.coerceIn(-range, range)
        if (_state.value.controller != null) pickup.fromScreen(DjInput.Control.Tempo, deck)
    }

    // ---- the pads

    private fun pad(deck: Int, pad: Int, shift: Boolean, down: Boolean) {
        val bit = 1 shl pad
        if (down) held[deck] = held[deck] or bit else if ((held[deck] and bit) == 0) return else held[deck] = held[deck] and bit.inv()
        when (_state.value.padModes[deck]) {
            PadMode.HotCue -> if (down) hotCue(deck, pad + 1, shift)
            PadMode.Loop -> loopPad(deck, pad, shift, down)
            PadMode.Jump -> if (down) beatJump(deck, pad)
            PadMode.Fx -> fxPad(deck, PadFx.entries[pad], down)
        }
    }

    /** What the pads were holding stops, as when the fingers come off them. */
    private fun releasePads(deck: Int) {
        val mask = held[deck]
        for (p in 0..7) if ((mask and (1 shl p)) != 0) pad(deck, p, shift = false, down = false)
        held[deck] = 0
    }

    private fun hotCue(deck: Int, slot: Int, shift: Boolean) {
        val info = _state.value.decks[deck]
        val track = info.track ?: return
        val marks = info.marks ?: return
        val cue = marks.marks.cue(slot)
        val me = decks[deck]
        when {
            shift -> if (cue != null) editMarks(track.hash) { it.marks.without(slot) }
            cue != null -> {
                val grid = marks.grid
                val at = if (me.shownPlaying && _state.value.quantize && grid != null) {
                    quantizedJumpMs(grid, timeOf(deck, me.shownPosition), cue.timeMs)
                } else {
                    cue.timeMs
                }
                me.send(Deck.Order.Jump(frameOf(deck, at) ?: return, play = true))
            }
            else -> {
                val now = timeOf(deck, me.shownPosition)
                // As rekordbox's quantize: on the beat.
                val at = marks.grid?.takeIf { _state.value.quantize }?.nearestBeatMs(now) ?: now
                editMarks(track.hash) { it.marks.with(Cue(slot, at)) }
            }
        }
    }

    private fun loopPad(deck: Int, pad: Int, shift: Boolean, down: Boolean) {
        val me = decks[deck]
        if (!down) {
            if (me.shownRolling) me.send(Deck.Order.RollOff)
            return
        }
        val beats = LOOP_BEATS[pad]
        val beatMs = beatMsOf(deck) ?: return noGrid()
        val now = timeOf(deck, me.shownPosition)
        if (shift) {
            if (!me.shownPlaying) return
            val start = loopStartMs(now, gridOf(deck), beats, beatMs, _state.value.quantize)
            me.send(Deck.Order.Roll(frameOf(deck, start) ?: return, frameOf(deck, start + beats * beatMs) ?: return))
            return
        }
        val looping = !me.shownLoopStart.isNaN() && !me.shownRolling
        when {
            looping && loopBeats[deck] == beats -> {
                me.send(Deck.Order.LoopOff)
                loopBeats[deck] = Double.NaN
            }
            looping -> {
                // Another length: the loop keeps its start, as rekordbox's.
                val start = me.shownLoopStart
                val track = tracks[deck] ?: return
                me.send(Deck.Order.Loop(start, start + beats * beatMs * track.rate / 1000))
                loopBeats[deck] = beats
            }
            else -> {
                val start = loopStartMs(now, gridOf(deck), beats, beatMs, _state.value.quantize)
                me.send(Deck.Order.Loop(frameOf(deck, start) ?: return, frameOf(deck, start + beats * beatMs) ?: return))
                loopBeats[deck] = beats
            }
        }
    }

    private fun beatJump(deck: Int, pad: Int) {
        val beatMs = beatMsOf(deck) ?: return noGrid()
        val track = tracks[deck] ?: return
        decks[deck].send(Deck.Order.Move(JUMP_BEATS[pad] * beatMs * track.rate / 1000))
    }

    private fun fxPad(deck: Int, fx: PadFx, down: Boolean) {
        val me = decks[deck]
        when (fx) {
            PadFx.Roll -> if (down) {
                if (!me.shownPlaying) return
                val beatMs = beatMsOf(deck) ?: return noGrid()
                val start = loopStartMs(timeOf(deck, me.shownPosition), gridOf(deck), fx.beats, beatMs, _state.value.quantize)
                me.send(Deck.Order.Roll(frameOf(deck, start) ?: return, frameOf(deck, start + fx.beats * beatMs) ?: return))
            } else {
                me.send(Deck.Order.RollOff)
            }
            PadFx.Brake -> me.send(Deck.Order.Brake(down))
            else -> {
                controls.padFx[deck] = if (down) controls.padFx[deck] or fx.bit else controls.padFx[deck] and fx.bit.inv()
                controls.changed()
            }
        }
    }

    private fun gridOf(deck: Int): Grid? = _state.value.decks[deck].marks?.grid

    /** A beat of the track, from its grid; from the library's tempo if it has none. */
    private fun beatMsOf(deck: Int): Double? {
        if (tracks[deck] == null) return null
        gridOf(deck)?.let { return it.beatMs }
        return _state.value.decks[deck].track?.bpm?.takeIf { it > 0 }?.let { 60_000 / it }
    }

    private fun noGrid() {
        if (tracks.any { it != null }) _state.update { it.copy(message = Message.NoGrid) }
    }

    private fun editMarks(hash: String, change: (TrackMarks) -> com.beatvault.core.marks.Marks) {
        scope?.launch {
            marksRepository.edit(hash, change)
            sender.send()
        }
    }

    // ---- sync

    private fun toggleSync(deck: Int) {
        if (synced[deck]) {
            synced[deck] = false
            if (_state.value.controller != null) pickup.fromScreen(DjInput.Control.Tempo, deck)
            return
        }
        val mine = gridOf(deck)
        val theirs = gridOf(1 - deck)
        if (mine == null || theirs == null || tracks[1 - deck] == null) {
            _state.update { it.copy(message = Message.SyncNoGrid) }
            return
        }
        if (matchingPitch(mine, theirs, decks[1 - deck].pitch, rangeOf(deck)) == null) {
            _state.update { it.copy(message = Message.SyncOutOfRange) }
            return
        }
        synced[deck] = true
        offset[deck] = 0.0
        adjusting[deck] = false
        // The other leads.
        if (synced[1 - deck]) {
            synced[1 - deck] = false
            if (_state.value.controller != null) pickup.fromScreen(DjInput.Control.Tempo, 1 - deck)
        }
        if (_state.value.controller != null) pickup.fromScreen(DjInput.Control.Tempo, deck)
    }

    /** Every few hundredths: sync, the loops the decks left, and the effects' beat. */
    private suspend fun follow() {
        while (true) {
            for (d in 0..1) {
                if (synced[d]) followSync(d)
                if (decks[d].shownLoopStart.isNaN()) loopBeats[d] = Double.NaN
                val beatMs = beatMsOf(d) ?: DEFAULT_BEAT_MS
                controls.beatFrames[d] = beatMs / (1 + decks[d].pitch) * rate / 1000
            }
            controls.changed()
            delay(FOLLOW_EVERY_MS)
        }
    }

    /** While a deck is synced: the other's tempo, and its beats on the other's. */
    private fun followSync(deck: Int) {
        val other = 1 - deck
        val mine = gridOf(deck)
        val theirs = gridOf(other)
        val track = tracks[deck]
        if (mine == null || theirs == null || track == null || tracks[other] == null) {
            synced[deck] = false
            return
        }
        val pitch = matchingPitch(mine, theirs, decks[other].pitch, rangeOf(deck))
        if (pitch == null) {
            synced[deck] = false
            return
        }
        decks[deck].pitch = pitch
        val me = decks[deck]
        val playing = me.shownPlaying && decks[other].shownPlaying
        if (adjusting[deck]) {
            // Moved by hand: sync lets it be, and keeps where it was left as the beats' place.
            if (me.held != 0.0 || System.currentTimeMillis() - adjustedAt[deck] < SETTLE_MS) return
            adjusting[deck] = false
            if (!playing) return
            val error = phaseError(mine.beatAt(timeOf(deck, me.shownPosition)) - offset[deck], theirs.beatAt(timeOf(other, decks[other].shownPosition)))
            offset[deck] = keptOffset(offset[deck], error)
            return
        }
        if (!playing || me.touched || me.phaseToCatch != 0.0) return
        if (me.shownRolling || me.shownBraking) return
        val error = phaseError(mine.beatAt(timeOf(deck, me.shownPosition)) - offset[deck], theirs.beatAt(timeOf(other, decks[other].shownPosition)))
        val frames = error * mine.beatMs * track.rate / 1000
        if (abs(frames) > track.rate * PHASE_SLACK_S) me.phaseToCatch = frames
    }

    /** Beats this deck must move to fall on the other's, −0.5..0.5; null without both grids. */
    private fun phaseErrorOf(deck: Int): Double? {
        val other = 1 - deck
        val mine = gridOf(deck) ?: return null
        val theirs = gridOf(other) ?: return null
        if (tracks[deck] == null || tracks[other] == null) return null
        return phaseError(mine.beatAt(timeOf(deck, decks[deck].shownPosition)), theirs.beatAt(timeOf(other, decks[other].shownPosition)))
    }

    /** ‹ ›, or the platter's edge: on a synced deck, the ear corrects where its beats go. */
    private fun adjust(deck: Int) {
        if (!synced[deck]) return
        adjusting[deck] = true
        adjustedAt[deck] = System.currentTimeMillis()
        decks[deck].phaseToCatch = 0.0
    }

    // ---- the controller

    private fun onMidi(message: ByteArray) {
        val input = mapping.read(message) ?: return
        onInput(input)
    }

    private fun onControllerOpened() {
        // What the lights showed is gone after a reset; and where the faders are, unknown.
        lit.clear()
        pickup.forget()
        midi.send(Ddj200.ASK_POSITIONS)
        log.add("pinchar", "mesa lista: posiciones pedidas")
    }

    /** What each light shows now, by its message without the value. */
    private val lit = HashMap<Int, Boolean>()

    private suspend fun lights() {
        while (true) {
            val blink = System.currentTimeMillis() / BLINK_MS % 2 == 0L
            val wanted = ArrayList<ByteArray>()
            val state = _state.value
            for (d in 0..1) {
                val loaded = tracks[d] != null
                val deck = decks[d]
                val playing = deck.shownPlaying
                wanted += Ddj200Mapping.Lights.play(d, playing || (loaded && blink))
                wanted += Ddj200Mapping.Lights.cue(d, loaded && (deck.atCue || (!playing && blink)))
                wanted += Ddj200Mapping.Lights.sync(d, synced[d])
                wanted += Ddj200Mapping.Lights.headphones(d, controls.cue[d])
                val cues = state.decks[d].marks?.marks
                val loop = loopBeats[d]
                for (p in 0..7) {
                    val shown = when (state.padModes[d]) {
                        PadMode.HotCue -> cues?.cue(p + 1) != null
                        PadMode.Loop -> !loop.isNaN() && loop == LOOP_BEATS[p]
                        PadMode.Jump, PadMode.Fx -> false
                    }
                    wanted += Ddj200Mapping.Lights.pad(d, p, loaded && (shown || (held[d] and (1 shl p)) != 0))
                }
            }
            for (message in wanted) {
                val key = (message[0].toInt() and 0xFF) * 256 + (message[1].toInt() and 0xFF)
                val on = message[2].toInt() != 0
                if (lit[key] != on) {
                    lit[key] = on
                    midi.send(message)
                }
            }
            delay(LIGHTS_EVERY_MS)
        }
    }

    private fun lightsOff(): List<ByteArray> = buildList {
        for (d in 0..1) {
            add(Ddj200Mapping.Lights.play(d, false))
            add(Ddj200Mapping.Lights.cue(d, false))
            add(Ddj200Mapping.Lights.sync(d, false))
            add(Ddj200Mapping.Lights.headphones(d, false))
            for (p in 0..7) add(Ddj200Mapping.Lights.pad(d, p, false))
        }
    }

    private fun sendAll(messages: List<ByteArray>) = messages.forEach(midi::send)

    // ---- the output

    private fun usbOutput(): AudioDeviceInfo? = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }

    /** A USB sound card when there is one: the DDJ-200's own cable goes there. */
    private fun route() {
        val usb = usbOutput()
        output.prefer(usb)
        _state.update { it.copy(usbOutput = usb != null) }
        log.add("pinchar", "salida preferida: ${usb?.let(::describe) ?: "la de Android"}")
    }

    companion object {
        /** E4 saw the fader's top as 0; up is slower, as on Pioneer's players. To be checked. */
        fun tempoOf(fader: Float): Double = (fader * 2 - 1).toDouble()

        /** The other way: where the fader is for −1..1 of its range. */
        fun faderOf(tempo: Double): Float = ((tempo.coerceIn(-1.0, 1.0) + 1) / 2).toFloat()

        /** rekordbox's ranges for the DDJ-200, Shift + Sync going through them: ±6, ±10, ±16 % and wide. */
        val TEMPO_RANGES = listOf(0.06, 0.10, 0.16, 1.0)
        const val DEFAULT_RANGE = 1

        /** rekordbox's Beat Loop pads, 1 to 8. */
        val LOOP_BEATS = listOf(0.25, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0)

        /** The Beat Jump pads, back and on in pairs: a beat, a bar, four bars, eight. */
        val JUMP_BEATS = listOf(-1.0, 1.0, -4.0, 4.0, -16.0, 16.0, -32.0, 32.0)

        /**
         * How much faster [mine] must play for the other deck's speed, with it at
         * [theirPitch]; at double or half, if that is nearer. Null if out of [range].
         */
        fun matchingPitch(mine: Grid, theirs: Grid, theirPitch: Double, range: Double): Double? {
            val target = theirs.bpm * (1 + theirPitch)
            var ratio = target / mine.bpm
            while (ratio > 1.5) ratio /= 2
            while (ratio < 0.75) ratio *= 2
            return (ratio - 1).takeIf { abs(it) <= range + 1e-9 }
        }

        /**
         * The offset sync keeps once a hand has moved a deck that was [error] beats from
         * where [old] put it: there it stays, the nearest way, −0.5..0.5.
         */
        fun keptOffset(old: Double, error: Double): Double {
            val kept = old - error
            return kept - kept.roundToLong()
        }

        /** Beats [mine] must move to fall on [theirs]: the nearest way, −0.5..0.5. */
        fun phaseError(mine: Double, theirs: Double): Double {
            val diff = (theirs - floor(theirs)) - (mine - floor(mine))
            return diff - (diff).roundToLong()
        }

        /**
         * Where a quantized hot cue lands when pressed at [nowMs], at once: a whole number of
         * beats from where the deck is, the nearest to [cueMs], so the beat goes on where it was.
         * Pressed early in a beat it lands that much after the cue; late, just before it, and the
         * cue comes on the next beat.
         */
        fun quantizedJumpMs(grid: Grid, nowMs: Double, cueMs: Double): Double =
            nowMs + ((cueMs - nowMs) / grid.beatMs).roundToLong() * grid.beatMs

        /**
         * Where a loop of [beats] starts if made at [nowMs]: quantized, on the last beat, or the
         * last fraction of one for shorter loops, so that what plays doesn't jump.
         */
        fun loopStartMs(nowMs: Double, grid: Grid?, beats: Double, beatMs: Double, quantize: Boolean): Double {
            if (!quantize || grid == null) return nowMs
            val step = minOf(beats, 1.0)
            val at = floor(grid.beatAt(nowMs) / step + 1e-6) * step
            return grid.downbeatMs + at * beatMs
        }

        fun deckName(deck: Int) = if (deck == 0) "A" else "B"

        const val SEARCH_S_PER_TICK = 0.05
        const val FOLLOW_EVERY_MS = 50L
        const val PHASE_SLACK_S = 0.004
        /** A hand off a synced deck this long: where it left it is kept. */
        const val SETTLE_MS = 400L
        const val LIGHTS_EVERY_MS = 40L
        const val BLINK_MS = 500L
        const val SHOW_WAVE_EVERY = 150 * 20
        const val WAVE_POLL_MS = 200L
        const val DEFAULT_BEAT_MS = 500.0
    }
}

/**
 * Soft takeover, as Traktor's and Mixxx's: when the screen moves a control, the controller's
 * stays where it was, and it only counts again once it gets to where the screen left it.
 * Meanwhile the screen shows where the controller's is. Thread-safe enough: one lock.
 */
class Pickup {
    private val hardware = HashMap<Int, Float>()
    private val waiting = HashSet<Int>()

    @Synchronized fun fromScreen(control: DjInput.Control, deck: Int) {
        if (hardware.containsKey(key(control, deck))) waiting += key(control, deck)
    }

    /** Whether the controller's [value] counts, the control being at [current]. */
    @Synchronized fun fromController(control: DjInput.Control, deck: Int, value: Float, current: Float): Boolean {
        val key = key(control, deck)
        val last = hardware.put(key, value)
        if (key !in waiting) return true
        val crossed = last != null && (last - current) * (value - current) <= 0f
        if (abs(value - current) <= CLOSE || crossed) {
            waiting -= key
            return true
        }
        return false
    }

    /** Where the controller's is while it waits to be picked up; null if it counts. */
    @Synchronized fun ghost(control: DjInput.Control, deck: Int): Float? {
        val key = key(control, deck)
        return if (key in waiting) hardware[key] else null
    }

    @Synchronized fun forget() {
        hardware.clear()
        waiting.clear()
    }

    private fun key(control: DjInput.Control, deck: Int) = control.ordinal * 2 + deck.coerceIn(0, 1)

    private companion object {
        const val CLOSE = 0.02f
    }
}
