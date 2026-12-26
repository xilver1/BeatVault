package com.beatvault.app.ui.lab

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.lab.Ddj200
import com.beatvault.app.lab.LabAudio
import com.beatvault.app.lab.LabLog
import com.beatvault.app.lab.MidiStats
import com.beatvault.app.lab.MidiWatch
import com.beatvault.app.lab.Power
import com.beatvault.app.lab.Tone
import com.beatvault.app.lab.UsbEntry
import com.beatvault.app.lab.audioOutputs
import com.beatvault.app.lab.describe
import com.beatvault.app.lab.power
import com.beatvault.app.lab.thermalName
import com.beatvault.app.lab.usbDevices
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LabOutput(val id: Int, val label: String)

data class LabUiState(
    val seconds: Long = 0,
    val power: Power? = null,
    val usb: List<UsbEntry> = emptyList(),
    val midiAvailable: Boolean = true,
    val midiDevices: List<String> = emptyList(),
    val midiPerSecond: Int = 0,
    val midiTotal: Int = 0,
    val lastMidi: String? = null,
    val controls: List<MidiStats.Control> = emptyList(),
    val outputs: List<LabOutput> = emptyList(),
    /** Null: the one Android chooses. */
    val output: Int? = null,
    val audio: LabAudio.Info? = null,
    val tone: Tone = Tone.Silence,
    val marks: Int = 0,
    val done: Set<String> = emptySet(),
    val log: List<LabLog.Line> = emptyList(),
    val file: String? = null,
)

/**
 * D0 of docs/dj/research.md: what Android sees of the hub, the DDJ-200, the sound card and
 * the power while they are plugged and unplugged, all of it written down to be read from the PC.
 */
@HiltViewModel
class LabViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val log: LabLog,
) : ViewModel() {
    private val _state = MutableStateFlow(LabUiState())
    val state: StateFlow<LabUiState> = _state.asStateFlow()

    private val stats = MidiStats()
    @Volatile private var lastMidi: String? = null
    private val audio = LabAudio(context, log)
    private val midi = MidiWatch(context, log, onMessage = ::onMidi)
    private val main = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)

    private val outputsChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            added.forEach { log.add(side(it), "aparece ${describe(it)}") }
            refreshOutputs()
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            removed.forEach { log.add(side(it), "desaparece ${describe(it)}") }
            refreshOutputs()
        }
    }

    /** Android tells of microphones here too: a sound card may bring one. */
    private fun side(device: AudioDeviceInfo) = if (device.isSink) "salida" else "entrada"

    private val thermal = PowerManager.OnThermalStatusChangedListener { log.add("calor", "estado ${thermalName(it)}") }

    init {
        log.begin()
        log.add("movil", "${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        log.add(
            "audio",
            "propiedades rate=${audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} " +
                "burst=${audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)} " +
                "baja_latencia=${context.packageManager.hasSystemFeature("android.hardware.audio.low_latency")} " +
                "pro=${context.packageManager.hasSystemFeature("android.hardware.audio.pro")}",
        )
        _state.update { it.copy(midiAvailable = midi.available, file = log.file?.name) }
        // It also tells, at once, the outputs that are already there.
        audioManager.registerAudioDeviceCallback(outputsChanged, main)
        if (Build.VERSION.SDK_INT >= 29) powerManager.addThermalStatusListener(Executor(main::post), thermal)
        midi.start()
        viewModelScope.launch { watch() }
        viewModelScope.launch {
            audio.info.collect { info -> _state.update { it.copy(audio = info) } }
        }
        viewModelScope.launch {
            log.lines.collect { lines -> _state.update { it.copy(log = lines) } }
        }
    }

    private fun onMidi(message: ByteArray, nanos: Long) {
        stats.add(message, nanos)
        val text = describe(message)
        lastMidi = text
        val lag = (System.nanoTime() - nanos) / 1e6
        log.add("midi", "$text  retraso_android=%.2fms".format(lag), onScreen = false)
        // A press, not the touch of the platter or a release: the click to measure.
        val status = message[0].toInt() and 0xF0
        if (status == 0x90 && message.size > 2 && message[2].toInt() != 0 && message[1].toInt() != 0x36) audio.click(nanos)
    }

    private suspend fun watch() {
        var lastUsb = emptyList<UsbEntry>()
        var lastPower: Power? = null
        var tick = 0L
        while (viewModelScope.isActive) {
            if (tick % 4 == 0L) {
                val usb = usbDevices(context)
                (usb - lastUsb.toSet()).forEach { log.add("usb", "conectado ${it.label} ${it.path}") }
                (lastUsb - usb.toSet()).forEach { log.add("usb", "desconectado ${it.label} ${it.path}") }
                lastUsb = usb
                val now = power(context)
                if (now != null) {
                    val before = lastPower
                    if (before == null || before.plug != now.plug || before.charging != now.charging) {
                        log.add("corriente", "enchufe=${now.plug} cargando=${now.charging} ${line(now)}")
                    } else if (tick % 40 == 0L) {
                        log.add("corriente", line(now), onScreen = false)
                    }
                    lastPower = now
                }
                _state.update { it.copy(usb = usb, power = now, seconds = tick / 4, midiDevices = midi.names()) }
            }
            val nanos = System.nanoTime()
            _state.update {
                it.copy(
                    midiPerSecond = stats.perSecond(nanos),
                    midiTotal = stats.total,
                    lastMidi = lastMidi,
                    controls = stats.controls(),
                )
            }
            if (tick % 20 == 0L) log.flush()
            tick++
            delay(250)
        }
    }

    private fun line(p: Power) =
        "${p.percent}% ${p.milliamps}mA ${p.millivolts}mV ${p.celsius}°C calor=${p.thermal}" + (p.headroom?.let { " margen=%.2f".format(it) } ?: "")

    private fun refreshOutputs() {
        val outputs = audioOutputs(context).map { LabOutput(it.id, describe(it)) }
        _state.update { state -> state.copy(outputs = outputs, output = state.output?.takeIf { id -> outputs.any { it.id == id } }) }
    }

    fun onPlay(on: Boolean) {
        if (on) audio.start(audioOutputs(context).find { it.id == _state.value.output }) else audio.stop()
    }

    fun onOutput(id: Int?) {
        _state.update { it.copy(output = id) }
        if (audio.info.value != null) onPlay(true)
    }

    fun onTone(tone: Tone) {
        audio.tone = tone
        _state.update { it.copy(tone = tone) }
        log.add("audio", "tono ${tone.name}")
    }

    fun onTestClick() = audio.click(System.nanoTime())

    fun onClearClicks() {
        audio.clearClicks()
        log.add("clic", "medidas a cero")
    }

    fun onMark() {
        val n = _state.value.marks + 1
        _state.update { it.copy(marks = n) }
        log.add("marca", "#$n")
    }

    fun onStep(key: String, text: String) {
        _state.update { it.copy(done = it.done + key) }
        log.add("paso", "$key hecho: $text")
    }

    fun onLights() {
        viewModelScope.launch {
            log.add("midi", "prueba de luces")
            for (on in listOf(0x7F, 0x00)) {
                for (deck in 0..1) {
                    Ddj200.DECK_LIGHTS.forEach { midi.send(byteArrayOf((0x90 + deck).toByte(), it.toByte(), on.toByte())) }
                    for (pad in 0 until 8) midi.send(byteArrayOf((0x97 + 2 * deck).toByte(), pad.toByte(), on.toByte()))
                }
                delay(1_500)
            }
        }
    }

    fun onAskPositions() {
        log.add("midi", "pido las posiciones de faders y ruedas")
        midi.send(Ddj200.ASK_POSITIONS)
    }

    fun onClearMidi() {
        stats.clear()
        lastMidi = null
        log.add("midi", "contadores a cero")
    }

    override fun onCleared() {
        audio.stop()
        midi.stop()
        audioManager.unregisterAudioDeviceCallback(outputsChanged)
        if (Build.VERSION.SDK_INT >= 29) powerManager.removeThermalStatusListener(thermal)
        log.add("sesion", "fin")
        log.end()
    }
}
