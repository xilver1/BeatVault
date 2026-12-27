package com.beatvault.app.dj

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.beatvault.app.lab.LabLog
import com.beatvault.app.lab.describe

/**
 * The sound of the two decks through the mixer, out of Android's quickest path: the one
 * measured in E3 at 23 ms from the controller to the phone's speaker. It starts with two
 * bursts of buffer and grows one at a time if the sound breaks.
 */
class DjOutput(
    private val manager: AudioManager,
    private val log: LabLog,
    val rate: Int,
    private val burst: Int,
    private val decks: Array<Deck>,
    private val mixer: Mixer,
    /** The session's recording, which gets the master while it records. */
    private val recorder: SessionRecorder? = null,
) {
    data class Info(val bufferFrames: Int, val underruns: Int, val routedTo: String?)

    @Volatile var info = Info(0, 0, null)
        private set

    @Volatile private var running = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    val isRunning: Boolean get() = running

    fun start(device: AudioDeviceInfo?) {
        if (running) return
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
            log.add("pinchar", "no se pudo abrir la salida: $it")
            return
        }
        if (device != null) track.setPreferredDevice(device)
        val frames = track.setBufferSizeInFrames(burst * START_BURSTS)
        info = Info(frames, 0, null)
        log.add(
            "pinchar",
            "salida abierta rate=$rate burst=$burst buffer=$frames baja_latencia=${track.performanceMode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY}",
        )
        track.addOnRoutingChangedListener({ routing ->
            val to = routing.routedDevice?.let(::describe)
            log.add("pinchar", "suena por: $to")
            info = info.copy(routedTo = to)
        }, Handler(Looper.getMainLooper()))
        this.track = track
        running = true
        thread = Thread({ play(track) }, "bv-dj-audio").also { it.start() }
    }

    /** Where the sound goes: null is where Android sends it. Changes on the way. */
    fun prefer(device: AudioDeviceInfo?) {
        track?.setPreferredDevice(device)
    }

    fun stop() {
        running = false
        thread?.join(1_000)
        thread = null
        track?.runCatching { stop(); release() }
        track = null
    }

    private fun play(track: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val one = Array(2) { FloatArray(2 * burst) }
        val out = FloatArray(2 * burst)
        val master = FloatArray(2 * burst)
        var underruns = 0
        var buffer = track.bufferSizeInFrames
        track.play()
        while (running) {
            decks[0].render(one[0], burst)
            decks[1].render(one[1], burst)
            val ring = recorder?.ring
            mixer.mix(one, out, burst, if (ring != null) master else null)
            ring?.write(master, burst)
            var offset = 0
            while (offset < out.size && running) {
                val n = track.write(out, offset, out.size - offset, AudioTrack.WRITE_BLOCKING)
                if (n < 0) {
                    log.add("pinchar", "error al escribir el sonido: $n")
                    running = false
                    break
                }
                offset += n
            }
            val now = track.underrunCount
            if (now != underruns) {
                if (buffer < burst * MAX_BURSTS) buffer = track.setBufferSizeInFrames(buffer + burst)
                log.add("pinchar", "corte de sonido (${now - underruns}, total $now): buffer a $buffer")
                underruns = now
                info = info.copy(bufferFrames = buffer, underruns = now)
            }
        }
    }

    companion object {
        const val START_BURSTS = 2
        const val MAX_BURSTS = 8

        fun rateOf(manager: AudioManager) = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000
        fun burstOf(manager: AudioManager) = manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 192
    }
}
