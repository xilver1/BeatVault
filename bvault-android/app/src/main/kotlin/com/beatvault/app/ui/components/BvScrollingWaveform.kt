package com.beatvault.app.ui.components

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DoubleState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.player.Waveform
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** How close it can be looked at, in dp for each second: from most of a minute to a single beat. */
val WaveZoom = 12f..600f
const val DEFAULT_WAVE_ZOOM = 110f

/** Standing up there is less room, and a few beats around are needed to know where one is. */
const val NARROW_WAVE_ZOOM = 75f

/** Beats closer than this are only noise. */
private val MIN_BEAT_GAP = 7.dp

/** Of the height, above and below the waveform, for the marks of the beats. */
private const val MARGIN = 0.12f

/**
 * The track running under a fixed needle, with its beats and hot cues. Dragging moves
 * it, and two fingers change the [zoom]. Times are those of the marks, in milliseconds.
 *
 * [position] is asked on every frame while [playing]; otherwise, only when [restingAt],
 * which is the same but now and then, changes. [onScrub] follows the finger, and [onSeek] comes when it lifts.
 */
@Composable
fun BvScrollingWaveform(
    waveform: Waveform?,
    grid: Grid?,
    cues: List<Cue>,
    durationMs: Double,
    position: () -> Double,
    playing: Boolean,
    restingAt: Double,
    zoom: Float,
    onZoom: (Float) -> Unit,
    label: String,
    value: String,
    onScrub: (Double?) -> Unit,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Whether [position] stumbles and is to be smoothed, as the music player's does; a DJ
     * deck's is steady, and changes speed, which the smoothing doesn't expect.
     */
    smooth: Boolean = true,
    /**
     * Instead of looking around and seeking, a finger moves the track as a hand moves a
     * record: the DJ mode's. The waveform then always shows where the track is.
     */
    jog: WaveJog? = null,
    /** A loop playing, in the marks' milliseconds: shown as a band. */
    loop: ClosedFloatingPointRange<Double>? = null,
    loopColor: Color = Color(0xFFFFB74D),
    /**
     * How fast the track plays, 1.05 for 5 % faster: it is drawn as heard, so that two decks
     * at the same tempo show their beats at the same gaps, all across, not only at the needle.
     */
    speed: Double = 1.0,
) {
    val palette = rememberWavePalette()
    val colors = BvTheme.colors
    val flags = rememberCueFlags()

    // Where the finger is.
    var held by remember { mutableStateOf<Double?>(null) }
    var touching by remember { mutableStateOf(false) }
    val now by rememberSteadyPosition(position, playing, restingAt, touching, smooth)
    LaunchedEffect(touching) { if (!touching) held = null }

    val scrub by rememberUpdatedState(onScrub)
    val seek by rememberUpdatedState(onSeek)
    val zoomTo by rememberUpdatedState(onZoom)
    val currentZoom by rememberUpdatedState(zoom)
    val end by rememberUpdatedState(durationMs)
    val hand by rememberUpdatedState(jog)
    val playSpeed by rememberUpdatedState(speed.coerceAtLeast(MIN_SPEED))
    Canvas(
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .semantics {
                contentDescription = label
                stateDescription = value
                val progress = if (durationMs > 0) (restingAt / durationMs).toFloat().coerceIn(0f, 1f) else 0f
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress {
                    onSeek(it.coerceIn(0f, 1f) * durationMs)
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var target = held ?: now
                    var moved = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers == 0) break
                        val pan = event.calculatePan()
                        if (!touching) {
                            moved += pan
                            // Up or down, it is the screen that moves.
                            if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                            if (fingers == 1 && abs(moved.x) < viewConfiguration.touchSlop) continue
                            touching = true
                            if (fingers == 1) hand?.touch(true)
                        }
                        val scale = event.calculateZoom()
                        if (scale != 1f) zoomTo((currentZoom * scale).coerceIn(WaveZoom.start, WaveZoom.endInclusive))
                        val jogging = hand
                        if (jogging != null) {
                            // Two fingers zoom; they don't scratch.
                            if (fingers == 1 && pan.x != 0f) jogging.move(-pan.x / (currentZoom * density) * 1000.0 * playSpeed)
                        } else if (pan.x != 0f) {
                            target = (target - pan.x / (currentZoom * density) * 1000 * playSpeed).coerceIn(0.0, end)
                            held = target
                            scrub(target)
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    if (!touching) return@awaitEachGesture
                    touching = false
                    hand?.let {
                        it.touch(false)
                        return@awaitEachGesture
                    }
                    if (held != null) seek(target)
                    scrub(null)
                }
            },
    ) {
        val view = WaveView(held ?: now, zoom * density / 1000.0 / speed.coerceAtLeast(MIN_SPEED), size.width, durationMs)
        if (waveform != null) drawWave(waveform, view, palette)
        if (loop != null) {
            val from = view.x(loop.start).coerceIn(-1f, size.width + 1)
            val to = view.x(loop.endInclusive).coerceIn(-1f, size.width + 1)
            drawRect(loopColor.copy(alpha = 0.22f), Offset(from, 0f), Size(to - from, size.height))
            drawRect(loopColor, Offset(from - 1, 0f), Size(2f, size.height))
            drawRect(loopColor, Offset(to - 1, 0f), Size(2f, size.height))
        }
        if (grid != null) drawBeats(grid, view, colors.beat, colors.downbeat)
        for (cue in cues) {
            val x = view.x(cue.timeMs)
            if (x < -flags.width || x > size.width) continue
            drawRect(cueColor(cue.color, colors.cue), Offset(x - 1, 0f), Size(2f, size.height))
            flags.draw(this, cue, x)
        }
        drawRect(colors.downbeat, Offset(size.width / 2 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

/** Slower than this, a track is not drawn any wider: a wide tempo fader goes down to a standstill. */
private const val MIN_SPEED = 0.1

/** A hand on the waveform as on a record: [touch] when it holds and lets go, [move] in between. */
interface WaveJog {
    fun touch(down: Boolean)

    /** Milliseconds of the track the finger moved it, forward positive. */
    fun move(ms: Double)
}

/** [position] on every frame while [playing]; otherwise, when [restingAt] or [touching] change. */
@Composable
internal fun rememberSteadyPosition(
    position: () -> Double,
    playing: Boolean,
    restingAt: Double,
    touching: Boolean,
    smooth: Boolean = true,
): DoubleState {
    val ask by rememberUpdatedState(position)
    val now = remember { mutableDoubleStateOf(position()) }
    // It also changes while playing, and starting over each time would show every stumble.
    LaunchedEffect(playing, touching, if (playing) null else restingAt) {
        now.doubleValue = ask()
        if (!playing) return@LaunchedEffect
        if (!smooth) {
            while (true) withInfiniteAnimationFrameMillis { now.doubleValue = ask() }
        }
        val clock = SteadyClock(now.doubleValue)
        while (true) withInfiniteAnimationFrameMillis { frame -> now.doubleValue = clock.at(frame, ask()) }
    }
    return now
}

/**
 * The position of the player, without its stumbles: it corrects itself by some
 * hundredths of a second now and then, which at this zoom is a visible jerk.
 */
internal class SteadyClock(private var now: Double) {
    private var lastFrame = -1L
    private var lastReal = Double.NaN
    private var movedAt = -1L

    /** At the frame of [frameMs], the player saying it is at [real]. */
    fun at(frameMs: Long, real: Double): Double {
        val elapsed = if (lastFrame < 0) 0L else frameMs - lastFrame
        lastFrame = frameMs
        if (real != lastReal) {
            if (!lastReal.isNaN()) movedAt = frameMs
            lastReal = real
        }
        // Loading, for instance. Not for a single frame: a correction backwards can look like it.
        if (movedAt < 0 || frameMs - movedAt >= STOPPED_MS) return now
        val predicted = now + elapsed
        val error = real - predicted
        now = if (abs(error) > JUMP_MS) real else predicted + error * (elapsed / SETTLE_MS).coerceAtMost(1.0)
        return now
    }

    private companion object {
        /** More than this is somebody going elsewhere. */
        const val JUMP_MS = 120.0
        const val STOPPED_MS = 50L
        const val SETTLE_MS = 1_000.0
    }
}

/** Which part of the track is on screen, [nowMs] being in the middle. */
internal class WaveView(private val nowMs: Double, val pxPerMs: Double, private val width: Float, durationMs: Double) {
    /** Whole pixels, counted from the start of the track: so nothing trembles as it moves. */
    fun x(timeMs: Double): Float = ((timeMs * pxPerMs).roundToLong() - (nowMs * pxPerMs).roundToLong() + (width / 2).toLong()).toFloat()
    fun timeAt(x: Float): Double = nowMs + (x - width / 2) / pxPerMs

    val fromMs = timeAt(0f).coerceAtLeast(0.0)
    val toMs = timeAt(width).coerceAtMost(durationMs)
}

/** How many columns of the waveform go in one of the screen's, so that this is at least a pixel wide. */
internal fun columnsPerBar(pxPerMs: Double): Int =
    ceil(1 / (pxPerMs * 1000 / Waveform.COLUMNS_PER_SECOND)).toInt().coerceAtLeast(1)

private fun DrawScope.drawWave(waveform: Waveform, view: WaveView, palette: List<Color>) {
    val msPerColumn = 1000.0 / Waveform.COLUMNS_PER_SECOND
    val group = columnsPerBar(view.pxPerMs)
    // Always grouped from the start of the track, or the bars would boil as it moves.
    var from = (view.fromMs / msPerColumn).toInt() / group * group
    val last = ceil(view.toMs / msPerColumn).toInt().coerceAtMost(waveform.size)
    val room = size.height * (1 - 2 * MARGIN)
    while (from < last) {
        val to = (from + group).coerceAtMost(waveform.size)
        var peak = 0f
        for (i in from until to) peak = maxOf(peak, waveform.height(i))
        val height = (room * peak).coerceAtLeast(1f)
        val left = view.x(from * msPerColumn)
        val width = view.x(to * msPerColumn) - left
        drawRect(palette[waveform.color(from, to)], Offset(left, (size.height - height) / 2), Size(width, height))
        from = to
    }
}

private fun DrawScope.drawBeats(grid: Grid, view: WaveView, beatColor: Color, downbeatColor: Color) {
    val gap = grid.beatMs * view.pxPerMs
    val step = when {
        gap >= MIN_BEAT_GAP.toPx() -> 1L
        gap * Grid.BAR >= MIN_BEAT_GAP.toPx() -> Grid.BAR.toLong()
        else -> return
    }
    val mark = 4.dp.toPx()
    var beat = Math.floorDiv(floor(grid.beatAt(view.fromMs)).toLong(), step) * step
    while (true) {
        val time = grid.timeOf(beat)
        if (time > view.toMs) break
        val isDownbeat = Math.floorMod(beat, Grid.BAR.toLong()) == 0L
        beat += step
        if (time < view.fromMs) continue
        val x = view.x(time)
        drawRect(if (isDownbeat) Color.White else beatColor, Offset(x, 0f), Size(if (isDownbeat) 2f else 1f, size.height), alpha = if (isDownbeat) 0.9f else 0.6f)
        tick(x, if (isDownbeat) mark * 1.5f else mark, if (isDownbeat) downbeatColor else beatColor)
    }
}

/** A triangle at each end of a beat's line, pointing inwards. */
private fun DrawScope.tick(x: Float, side: Float, color: Color) {
    for ((edge, tip) in listOf(0f to side, size.height to size.height - side)) {
        drawPath(
            Path().apply {
                moveTo(x - side / 2, edge)
                lineTo(x + side / 2, edge)
                lineTo(x, tip)
                close()
            },
            color,
        )
    }
}

@Preview(widthDp = 640)
@Composable
private fun ScrollingWaveformPreview() {
    BvTheme {
        Surface {
            BvScrollingWaveform(
                waveform = remember { previewWaveform },
                grid = Grid(128.6, 0.0),
                cues = listOf(Cue(1, 37_330.0), Cue(5, 41_000.0, 0x2A)),
                durationMs = 90_000.0,
                position = { 39_000.0 },
                playing = false,
                restingAt = 39_000.0,
                zoom = DEFAULT_WAVE_ZOOM,
                onZoom = {},
                label = "",
                value = "",
                onScrub = {},
                onSeek = {},
                modifier = Modifier.height(BvTheme.spacing.waveform),
            )
        }
    }
}
