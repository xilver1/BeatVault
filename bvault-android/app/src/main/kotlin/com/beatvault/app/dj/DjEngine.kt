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

/**
 * The DJ mode's two decks, its mixer and its controller, alive while the mode is open:
 * [start] when it opens, [stop] when it closes. Whatever the controller or the screen does
 * comes through [onInput] and [set].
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
    )

    enum class Message { DeckPlaying, LoadFailed, SyncNoGrid, SyncOutOfRange }

    /** What moves all the time, read when it is drawn. */
    data class Live(
        val timeMs: Double,
        val durationMs: Double,
        val playing: Boolean,
        val atCue: Boolean,
        val cueMs: Double,
        /** −1..1 of [Deck.TEMPO_RANGE]. */
        val tempo: Double,
        /** At the tempo it plays now; null without a grid. */
        val bpm: Double?,
        val synced: Boolean,
        val decoded: Float,
        val headphones: Boolean,
    )

    private val manager = context.getSystemService(AudioManager::class.java)
    val rate = DjOutput.rateOf(manager)
    private val burst = DjOutput.burstOf(manager)
    private val decks = Array(2) { Deck(rate) }
    val controls = MixerControls()
    private val mixer = Mixer(rate, controls)
    private val output = DjOutput(manager, log, rate, burst, decks, mixer)
    private val mapping = Ddj200Mapping()
    private val main = Handler(Looper.getMainLooper())
    private val midi = MidiWatch(context, log, onOpened = ::onControllerOpened, onMessage = { message, _ -> onMidi(message) })

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var scope: CoroutineScope? = null
    private val tracks = arrayOfNulls<DecodedTrack>(2)
    private val loads = arrayOfNulls<Job>(2)
    private val synced = BooleanArray(2)

    /** After sync, the tempo fader is somewhere else: it only counts again once it gets there. */
    private val takeover = BooleanArray(2)
    private val cache = File(context.cacheDir, "dj")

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
        route()
        scope.launch { followSync() }
        // The controller is opened and written to from the main thread.
        scope.launch(Dispatchers.Main) { lights() }
        scope.launch {
            while (isActive) {
                val name = midi.names().firstOrNull()
                val to = output.info.routedTo
                _state.update { if (it.controller == name && it.output == to) it else it.copy(controller = name, output = to) }
                delay(500)
            }
        }
    }

    fun stop() {
        val scope = scope ?: return
        this.scope = null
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
        }
        lit.clear()
        DjService.stop(context)
        _state.value = State(routing = _state.value.routing)
        log.add("pinchar", "fin")
        log.end()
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
            if (served.await() == null) drawWave(deck, track, decoded)
        }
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
        return Live(
            timeMs = timeOf(deck, d.shownPosition),
            durationMs = duration,
            playing = d.shownPlaying,
            atCue = d.atCue,
            cueMs = timeOf(deck, d.shownCue),
            tempo = d.tempo,
            bpm = grid?.let { it.bpm * (1 + d.tempo * Deck.TEMPO_RANGE) },
            synced = synced[deck],
            decoded = track?.progress(info.track?.durationSecs) ?: 0f,
            headphones = controls.cue[deck],
        )
    }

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
            is DjInput.Pad -> if (input.down) pad(input.deck, input.pad + 1, input.shift)
            is DjInput.Touch -> decks[input.deck].touched = input.down
            is DjInput.Scratch -> decks[input.deck].scratch(input.ticks)
            is DjInput.Nudge -> decks[input.deck].nudge(input.ticks)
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

    /** A fader or knob, from the controller or the screen. */
    fun set(control: DjInput.Control, deck: Int, value: Float, fromController: Boolean = false) {
        when (control) {
            DjInput.Control.Tempo -> {
                val tempo = tempoOf(value)
                if (synced[deck]) return
                if (fromController && takeover[deck]) {
                    if (abs(tempo - decks[deck].tempo) > TAKEOVER) return
                    takeover[deck] = false
                }
                decks[deck].tempo = tempo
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

    fun setRouting(routing: Routing) {
        controls.routing = routing
        _state.update { it.copy(routing = routing) }
        log.add("pinchar", "salida: $routing")
    }

    // ---- hot cues

    private fun pad(deck: Int, slot: Int, shift: Boolean) {
        val info = _state.value.decks[deck]
        val track = info.track ?: return
        val marks = info.marks ?: return
        val cue = marks.marks.cue(slot)
        when {
            shift -> if (cue != null) editMarks(track.hash) { it.marks.without(slot) }
            cue != null -> frameOf(deck, cue.timeMs)?.let { decks[deck].send(Deck.Order.Jump(it, play = true)) }
            else -> {
                val now = timeOf(deck, decks[deck].shownPosition)
                // As rekordbox's quantize: on the beat.
                val at = marks.grid?.nearestBeatMs(now) ?: now
                editMarks(track.hash) { it.marks.with(Cue(slot, at)) }
            }
        }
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
            takeover[deck] = true
            return
        }
        val mine = _state.value.decks[deck].marks?.grid
        val theirs = _state.value.decks[1 - deck].marks?.grid
        if (mine == null || theirs == null || tracks[1 - deck] == null) {
            _state.update { it.copy(message = Message.SyncNoGrid) }
            return
        }
        if (matchingTempo(mine, theirs, decks[1 - deck].tempo) == null) {
            _state.update { it.copy(message = Message.SyncOutOfRange) }
            return
        }
        synced[deck] = true
        // The other leads.
        if (synced[1 - deck]) {
            synced[1 - deck] = false
            takeover[1 - deck] = true
        }
        takeover[deck] = true
    }

    /** While a deck is synced: the other's tempo, and its beats on the other's. */
    private suspend fun followSync() {
        while (true) {
            for (d in 0..1) if (synced[d]) follow(d)
            delay(SYNC_EVERY_MS)
        }
    }

    private fun follow(deck: Int) {
        val other = 1 - deck
        val mine = _state.value.decks[deck].marks?.grid
        val theirs = _state.value.decks[other].marks?.grid
        val track = tracks[deck]
        if (mine == null || theirs == null || track == null || tracks[other] == null) {
            synced[deck] = false
            return
        }
        val tempo = matchingTempo(mine, theirs, decks[other].tempo)
        if (tempo == null) {
            synced[deck] = false
            return
        }
        decks[deck].tempo = tempo
        val me = decks[deck]
        if (!me.shownPlaying || !decks[other].shownPlaying || me.touched || me.phaseToCatch != 0.0) return
        val error = phaseError(mine.beatAt(timeOf(deck, me.shownPosition)), theirs.beatAt(timeOf(other, decks[other].shownPosition)))
        val frames = error * mine.beatMs * track.rate / 1000
        if (abs(frames) > track.rate * PHASE_SLACK_S) me.phaseToCatch = frames
    }

    // ---- the controller

    private fun onMidi(message: ByteArray) {
        val input = mapping.read(message) ?: return
        onInput(input)
    }

    private fun onControllerOpened() {
        // What the lights showed is gone after a reset; and where the faders are, unknown.
        lit.clear()
        midi.send(Ddj200.ASK_POSITIONS)
        log.add("pinchar", "mesa lista: posiciones pedidas")
    }

    /** What each light shows now, by its message without the value. */
    private val lit = HashMap<Int, Boolean>()

    private suspend fun lights() {
        while (true) {
            val blink = System.currentTimeMillis() / BLINK_MS % 2 == 0L
            val wanted = ArrayList<ByteArray>()
            for (d in 0..1) {
                val loaded = tracks[d] != null
                val deck = decks[d]
                val playing = deck.shownPlaying
                wanted += Ddj200Mapping.Lights.play(d, playing || (loaded && blink))
                wanted += Ddj200Mapping.Lights.cue(d, loaded && (deck.atCue || (!playing && blink)))
                wanted += Ddj200Mapping.Lights.sync(d, synced[d])
                wanted += Ddj200Mapping.Lights.headphones(d, controls.cue[d])
                val cues = _state.value.decks[d].marks?.marks
                for (p in 0..7) wanted += Ddj200Mapping.Lights.pad(d, p, loaded && cues?.cue(p + 1) != null)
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

        /**
         * The tempo for [mine] to play at [theirs]' speed with the other deck at [theirTempo];
         * at double or half, if that is nearer. Null if it is out of range.
         */
        fun matchingTempo(mine: Grid, theirs: Grid, theirTempo: Double): Double? {
            val target = theirs.bpm * (1 + theirTempo * Deck.TEMPO_RANGE)
            var ratio = target / mine.bpm
            while (ratio > 1.5) ratio /= 2
            while (ratio < 0.75) ratio *= 2
            val tempo = (ratio - 1) / Deck.TEMPO_RANGE
            return tempo.takeIf { abs(it) <= 1.0 }
        }

        /** Beats [mine] must move to fall on [theirs]: the nearest way, −0.5..0.5. */
        fun phaseError(mine: Double, theirs: Double): Double {
            val diff = (theirs - floor(theirs)) - (mine - floor(mine))
            return diff - (diff).roundToLong()
        }

        fun deckName(deck: Int) = if (deck == 0) "A" else "B"

        const val TAKEOVER = 0.03
        const val SEARCH_S_PER_TICK = 0.05
        const val SYNC_EVERY_MS = 50L
        const val PHASE_SLACK_S = 0.004
        const val LIGHTS_EVERY_MS = 40L
        const val BLINK_MS = 500L
        const val SHOW_WAVE_EVERY = 150 * 20
        const val WAVE_POLL_MS = 200L
    }
}
