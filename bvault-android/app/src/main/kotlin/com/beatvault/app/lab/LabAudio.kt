package com.beatvault.app.lab

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The laboratory's own sound: Android's quickest output path, without the music player. Every
 * click says when Android expects it to leave the phone, counted from the button press; the
 * recording of a second phone says how much more the cable, the sound card and the air add.
 */
class LabAudio(private val context: Context, private val log: LabLog) {
    data class Info(
        val rate: Int,
        val burst: Int,
        val bufferFrames: Int,
        val lowLatency: Boolean,
        val routedTo: String?,
        val underruns: Int,
        val clicks: Spread?,
    ) {
        val bufferMs get() = bufferFrames * 1000.0 / rate
    }

    private val _info = MutableStateFlow<Info?>(null)
    /** Null while it is not playing. */
    val info: StateFlow<Info?> = _info.asStateFlow()

    @Volatile private var running = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null
    private val clickAt = AtomicLong(0)
    private val latencies = ArrayList<Double>()

    @Volatile var tone = Tone.Silence

    /** A click as soon as possible, for a press that happened at [nanos] ([System.nanoTime]). */
    fun click(nanos: Long) {
        if (running) clickAt.set(nanos)
    }

    fun clearClicks() {
        synchronized(latencies) { latencies.clear() }
        _info.value = _info.value?.copy(clicks = null)
    }

    /** [device] null lets Android choose, as it would for the music. */
    fun start(device: AudioDeviceInfo?) {
        stop()
        val manager = context.getSystemService(AudioManager::class.java)
        val rate = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000
        val burst = manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 192
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrElse {
            log.add("audio", "no se pudo abrir la salida: $it")
            return
        }
        if (device != null) track.setPreferredDevice(device)
        // Two bursts: the least that usually holds without breaking.
        val frames = track.setBufferSizeInFrames(burst * 2)
        val lowLatency = track.performanceMode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
        log.add(
            "audio",
            "abierta rate=$rate burst=$burst buffer=$frames (${"%.1f".format(frames * 1000.0 / rate)} ms) " +
                "capacidad=${track.bufferCapacityInFrames} baja_latencia=$lowLatency pedida=${device?.let(::describe) ?: "la de Android"}",
        )
        track.addOnRoutingChangedListener({ routing ->
            val to = routing.routedDevice?.let(::describe)
            log.add("audio", "suena por: $to")
            _info.value = _info.value?.copy(routedTo = to)
        }, Handler(Looper.getMainLooper()))
        this.track = track
        _info.value = Info(rate, burst, frames, lowLatency, null, 0, null)
        running = true
        thread = Thread({ play(track, rate, burst) }, "bv-lab-audio").also { it.start() }
    }

    fun stop() {
        if (!running && thread == null) return
        running = false
        thread?.join(1_000)
        thread = null
        track?.runCatching { stop(); release() }
        track = null
        _info.value = null
        log.add("audio", "parada")
    }

    private fun play(track: AudioTrack, rate: Int, burst: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val synth = LabSynth(rate)
        val buffer = FloatArray(2 * burst)
        val stamp = AudioTimestamp()
        var written = 0L
        var underruns = 0
        track.play()
        while (running) {
            synth.tone = tone
            val pressed = clickAt.getAndSet(0)
            val clickFrame = written
            if (pressed != 0L) synth.click()
            synth.fill(buffer, burst)
            var offset = 0
            while (offset < buffer.size && running) {
                val n = track.write(buffer, offset, buffer.size - offset, AudioTrack.WRITE_BLOCKING)
                if (n < 0) {
                    log.add("audio", "error al escribir: $n")
                    running = false
                    break
                }
                offset += n
            }
            written += burst
            if (pressed != 0L) measure(track, stamp, clickFrame, pressed, rate)
            val now = track.underrunCount
            if (now != underruns) {
                log.add("audio", "corte de sonido: ${now - underruns} (total $now)")
                underruns = now
                _info.value = _info.value?.copy(underruns = now)
            }
        }
    }

    private fun measure(track: AudioTrack, stamp: AudioTimestamp, frame: Long, pressed: Long, rate: Int) {
        if (!track.getTimestamp(stamp)) {
            log.add("clic", "sin hora de Android todavía")
            return
        }
        val ms = (heardAt(frame, stamp.framePosition, stamp.nanoTime, rate) - pressed) / 1e6
        val spread = synchronized(latencies) {
            latencies += ms
            Spread.of(latencies)
        }
        log.add("clic", "Android estima %.1f ms desde la pulsación".format(ms))
        _info.value = _info.value?.copy(clicks = spread)
    }
}
