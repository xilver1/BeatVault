package com.beatvault.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.CueColors
import com.beatvault.core.player.Waveform
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Of what is already played. The eye goes to what is to come, as in rekordbox. */
private const val PLAYED_ALPHA = 0.4f

/** Of the peaks, behind the average loudness: music made for clubs peaks all the time. */
private const val PEAK_ALPHA = 0.45f

/**
 * The whole track at a glance. Touch or drag to move: [onScrub] follows the finger and
 * [onSeek] comes when it lifts. Without a [waveform] it is a flat line that works the
 * same. [progress] and what the callbacks get go from 0 to 1.
 */
@Composable
fun BvWaveform(
    waveform: Waveform?,
    progress: Float,
    label: String,
    value: String,
    onScrub: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    cues: List<Cue> = emptyList(),
    height: Dp = BvTheme.spacing.waveform,
) {
    val palette = rememberWavePalette()
    val head = BvTheme.colors.downbeat
    val flags = rememberCueFlags()
    // The gesture outlives recompositions, and must not call what it started with.
    val scrub by rememberUpdatedState(onScrub)
    val seek by rememberUpdatedState(onSeek)
    val at by rememberUpdatedState(progress)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = label
                stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress {
                    onSeek(it.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var target = at(down.position.x)
                    scrub(target)
                    val lifted = drag(down.id) { change ->
                        change.consume()
                        target = at(change.position.x)
                        scrub(target)
                    }
                    if (lifted) seek(target)
                    scrub(null)
                }
            }
            .drawWithCache {
                // Worked out once, and not each time the track moves on.
                val columns = waveform?.let { overview(it, size.width.toInt().coerceAtLeast(1)) }
                onDrawBehind {
                    if (columns == null) {
                        drawRect(palette.first(), Offset(0f, size.height - 1), Size(size.width, 1f), PLAYED_ALPHA)
                    }
                    columns?.forEachIndexed { x, column ->
                        val alpha = if (x < at * size.width) PLAYED_ALPHA else 1f
                        bar(x.toFloat(), 1f, column.peak, palette[column.color], alpha * PEAK_ALPHA)
                        bar(x.toFloat(), 1f, column.average, palette[column.color], alpha)
                    }
                }
            },
    ) {
        val duration = waveform?.durationMs
        if (duration != null) {
            cues.forEach { cue -> flags.draw(this, cue, (cue.timeMs / duration * size.width).toFloat().coerceAtMost(size.width - flags.width)) }
        }
        drawRect(head, Offset((size.width * progress - 1).coerceIn(0f, size.width - 2), 0f), Size(2f, size.height))
    }
}

/** From the bottom up: there is no more to see in the other half. */
private fun DrawScope.bar(x: Float, width: Float, height: Float, color: Color, alpha: Float) =
    drawRect(color, Offset(x, size.height * (1 - height)), Size(width, size.height * height), alpha)

internal class OverviewColumn(val peak: Float, val average: Float, /** In the palette. */ val color: Int)

/** [waveform] in [width] columns. */
internal fun overview(waveform: Waveform, width: Int): List<OverviewColumn> = List(width) { x ->
    val from = (x.toLong() * waveform.size / width).toInt()
    val to = ((x + 1L) * waveform.size / width).toInt().coerceIn(from + 1, waveform.size)
    var peak = 0f
    var sum = 0f
    for (i in from until to) {
        val height = waveform.height(i)
        peak = maxOf(peak, height)
        sum += height
    }
    OverviewColumn(peak, sum / (to - from), waveform.color(from, to))
}

/** The colour of a stretch, as a place in the palette: its bands, averaged. */
internal fun Waveform.color(from: Int, to: Int): Int {
    if (to - from == 1) return paletteIndex(low(from), mid(from), high(from))
    var low = 0
    var mid = 0
    var high = 0
    for (i in from until to) {
        low += low(i)
        mid += mid(i)
        high += high(i)
    }
    val count = (to - from).toFloat()
    return paletteIndex((low / count).roundToInt(), (mid / count).roundToInt(), (high / count).roundToInt())
}

private fun paletteIndex(low: Int, mid: Int, high: Int) = low * 64 + mid * 8 + high

/** Every colour a column can have, mixed beforehand. */
@Composable
internal fun rememberWavePalette(): List<Color> {
    val colors = BvTheme.colors
    return remember(colors) { List(512) { mix(it / 64, it / 8 % 8, it % 8, colors.waveformLow, colors.waveformMid, colors.waveformHigh) } }
}

/** What was seen to come closest to rekordbox's screen, with two very different songs. */
private const val MID_WEIGHT = 1.5f
private const val HIGH_WEIGHT = 0.3f

/** By how much each band weighs, squared so that the strongest shows. */
internal fun mix(low: Int, mid: Int, high: Int, lows: Color, mids: Color, highs: Color): Color {
    val weights = listOf(low * low * 1f, mid * mid * MID_WEIGHT, high * high * HIGH_WEIGHT)
    val total = weights.sum()
    if (total == 0f) return lows
    fun channel(of: Color.() -> Float) = (lows.of() * weights[0] + mids.of() * weights[1] + highs.of() * weights[2]) / total
    return Color(channel { red }, channel { green }, channel { blue })
}

@Composable
fun Cue.displayColor(): Color = cueColor(color, BvTheme.colors.cue)

internal fun cueColor(code: Int, default: Color): Color = CueColors[code]?.let { Color(0xFF000000 or it.toLong()) } ?: default

/** Draws the letters of hot cues on a waveform. */
internal class CueFlags(private val letters: List<TextLayoutResult>, val width: Float, private val default: Color, private val ink: Color) {
    /** With its top left corner at [x]. */
    fun draw(scope: DrawScope, cue: Cue, x: Float) = with(scope) {
        val text = letters[cue.slot - 1]
        drawRect(cueColor(cue.color, default), Offset(x, 0f), Size(width, width))
        drawText(text, ink, Offset(x + (width - text.size.width) / 2, (width - text.size.height) / 2))
    }
}

@Composable
internal fun rememberCueFlags(): CueFlags {
    val measurer: TextMeasurer = rememberTextMeasurer()
    val style = BvTheme.type.numericSmall.copy(fontWeight = FontWeight.Bold)
    val colors = BvTheme.colors
    val width = BvTheme.spacing.cueFlag
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(measurer, style, colors, density) {
        // Part of the drawing: it doesn't grow with the text of the phone, which would cover it.
        val sized = with(density) { style.copy(fontSize = (width * 0.75f).toSp(), lineHeight = width.toSp()) }
        val letters = (1..Cue.SLOTS).map { measurer.measure(Cue.letterOf(it).toString(), sized) }
        CueFlags(letters, with(density) { width.toPx() }, colors.cue, colors.onCue)
    }
}

/** A minute and a half of four to the floor, with a breakdown. */
internal val previewWaveform = Waveform(
    ByteArray(27_000) { b ->
        val i = b / 2
        val beat = i % 70 / 70f
        val breakdown = i in 6_000..9_000
        val height = (31 * if (breakdown) 0.2f + 0.1f * sin(i * PI / 40).toFloat() else (1 - beat) * (1 - beat)).toInt()
        val (low, mid, high) = if (breakdown) Triple(1, 7, 3) else if (beat < 0.5f) Triple(7, 2, 1) else Triple(3, 3, 7)
        val column = low shl 13 or (mid shl 10) or (high shl 7) or (height shl 2)
        (if (b % 2 == 0) column shr 8 else column).toByte()
    },
)

@Preview
@Composable
private fun WaveformPreview() {
    BvTheme { Surface { BvWaveform(remember { previewWaveform }, 0.4f, "", "", {}, {}, cues = listOf(Cue(1, 0.0), Cue(2, 40_000.0, 0x2A))) } }
}
