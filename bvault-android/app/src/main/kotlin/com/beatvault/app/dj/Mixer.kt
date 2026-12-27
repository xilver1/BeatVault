package com.beatvault.app.dj

/** Where master and headphones go on the two sides of the one stereo output. */
enum class Routing {
    /** Master in stereo, no headphones: a speaker or a sound system alone. */
    Stereo,

    /**
     * The DDJ-200's split cable: headphones on one side and master on the other, both mono.
     * Pioneer's guide puts the headphones on the left.
     */
    Split,

    /** The same, the other way round, for a cable wired the other way. */
    SplitSwapped,
}

/** The mixer's controls, set by the controller or the screen; read once per block. */
class MixerControls {
    val volume = floatArrayOf(1f, 1f)
    val low = floatArrayOf(0.5f, 0.5f)
    val mid = floatArrayOf(0.5f, 0.5f)
    val high = floatArrayOf(0.5f, 0.5f)
    val filter = floatArrayOf(0.5f, 0.5f)

    /** Sent to the headphones, before its fader. */
    val cue = booleanArrayOf(false, false)
    @Volatile var crossfader = 0.5f

    /** The headphones hear the master instead of what is cued. */
    @Volatile var headphonesMaster = false

    /** What the CFX knobs (filter) do. */
    @Volatile var colorFx = ColorFx.Filter

    /** The pads' effects held on each channel, as [PadFx.bit]s. */
    val padFx = intArrayOf(0, 0)

    /** A beat of each deck at the speed it plays, in output frames: for the effects' time. */
    val beatFrames = doubleArrayOf(24_000.0, 24_000.0)
    @Volatile var routing = Routing.Stereo

    /** Written after the arrays change; read first, it makes them seen by the audio thread. */
    @Volatile var stamp = 0
        private set

    fun changed() { stamp++ }
}

/**
 * Two channels to one stereo output: EQ, effects, faders, crossfader, a limiter, and the
 * headphones' mix where the routing has room for it. Audio thread only.
 */
class Mixer(rate: Int, private val controls: MixerControls) {
    private val strips = arrayOf(ChannelStrip(rate), ChannelStrip(rate))
    private val effects = arrayOf(ChannelEffects(rate), ChannelEffects(rate))
    private val gains = floatArrayOf(0f, 0f)

    // Nothing is created while sound is made: the garbage collector would be heard.
    private val wanted = FloatArray(2)
    private val cue = BooleanArray(2)

    /**
     * [decks] are each deck's [frames] frames of left and right, changed in place by the
     * EQ; [out] receives the output, and [master], if given, the master alone in stereo,
     * whatever the routing: what a recording keeps.
     */
    fun mix(decks: Array<FloatArray>, out: FloatArray, frames: Int, master: FloatArray? = null) {
        @Suppress("UNUSED_VARIABLE")
        val seen = controls.stamp
        val x = controls.crossfader
        wanted[0] = Curves.fader(controls.volume[0]) * Curves.crossfaderA(x)
        wanted[1] = Curves.fader(controls.volume[1]) * Curves.crossfaderB(x)
        cue[0] = controls.cue[0]
        cue[1] = controls.cue[1]
        val color = controls.colorFx
        for (d in 0..1) {
            val knob = controls.filter[d]
            strips[d].set(controls.low[d], controls.mid[d], controls.high[d], if (color == ColorFx.Filter) knob else 0.5f)
            effects[d].set(controls.padFx[d], color, if (color == ColorFx.Filter) 0.5f else knob, controls.beatFrames[d])
        }
        val routing = controls.routing
        val headMaster = controls.headphonesMaster
        val anyCue = cue[0] || cue[1]
        for (i in 0 until frames) {
            var masterL = 0f
            var masterR = 0f
            var phones = 0f
            for (d in 0..1) {
                // A fader moving in steps would be heard as steps: glide across the block.
                val g = gains[d] + (wanted[d] - gains[d]) * (i + 1) / frames
                val fx = effects[d]
                fx.process(strips[d].process(decks[d][2 * i], 0), strips[d].process(decks[d][2 * i + 1], 1))
                val l = fx.outL
                val r = fx.outR
                masterL += l * g
                masterR += r * g
                if (cue[d]) phones += (l + r) * 0.5f
            }
            val left: Float
            val right: Float
            when (routing) {
                Routing.Stereo -> {
                    left = masterL
                    right = masterR
                }
                else -> {
                    val master = (masterL + masterR) * 0.5f
                    val heard = if (headMaster || !anyCue) master else phones
                    if (routing == Routing.Split) {
                        left = heard
                        right = master
                    } else {
                        left = master
                        right = heard
                    }
                }
            }
            out[2 * i] = Curves.limit(left)
            out[2 * i + 1] = Curves.limit(right)
            if (master != null) {
                master[2 * i] = Curves.limit(masterL)
                master[2 * i + 1] = Curves.limit(masterR)
            }
        }
        gains[0] = wanted[0]
        gains[1] = wanted[1]
    }
}
