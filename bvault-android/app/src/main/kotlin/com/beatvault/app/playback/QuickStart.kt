package com.beatvault.app.playback

import android.content.Context
import android.media.AudioTrack
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the music should answer at once, as when jumping between hot cues. Otherwise it
 * goes the way that Android has for saving battery, which takes longer to be heard.
 */
@Singleton
class QuickStart @Inject constructor() {
    @Volatile var wanted = false
}

/** The player's own, except for how soon the sound comes out after a jump. */
@OptIn(UnstableApi::class)
internal class QuickStartRenderers(context: Context, private val quick: QuickStart) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
        // Every jump opens a new output, so this is asked each time.
        val outputs = AudioTrackAudioOutputProvider.Builder(context)
            .setAudioTrackBuilderModifier { builder, _ ->
                if (quick.wanted) builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            .build()
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioOutputProvider(StartingEarly(outputs))
            .build()
    }
}

/** Android waits until its buffer is full, which is half a second of sound to decode. */
@OptIn(UnstableApi::class)
private class StartingEarly(outputs: AudioOutputProvider) : ForwardingAudioOutputProvider(outputs) {
    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        if (Build.VERSION.SDK_INT >= 31 && !config.isOffload && output is AudioTrackAudioOutput) {
            output.audioTrack.setStartThresholdInFrames((config.sampleRate * START_S).toInt())
        }
        return output
    }

    private companion object {
        const val START_S = 0.02
    }
}
