package com.beatvault.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.player.Waveform
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val MIN_HEIGHT = 0.04f
private const val PENDING_ALPHA = 0.35f

/**
 * The track at a glance, played part lit. Touch or drag to move: [onScrub] follows
 * the finger and [onSeek] comes when it lifts. Without a [waveform] it is a flat
 * line that works the same. [progress] and what the callbacks get go from 0 to 1.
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
) {
    val colors = BvTheme.colors
    val bar = BvTheme.spacing.waveformBar
    val gap = BvTheme.spacing.waveformGap
    val head = MaterialTheme.colorScheme.onSurface
    // The gesture outlives recompositions, and must not call what it started with.
    val scrub by rememberUpdatedState(onScrub)
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(BvTheme.spacing.waveform)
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
            },
    ) {
        val step = bar.toPx() + gap.toPx()
        val count = (size.width / step).toInt().coerceAtLeast(1)
        val bars = waveform?.let { bars(it, count) }
        for (i in 0 until count) {
            val column = bars?.get(i)
            val height = size.height * (column?.height ?: 0f).coerceAtLeast(MIN_HEIGHT)
            val color = column?.color(colors.waveformLow, colors.waveformMid, colors.waveformHigh) ?: colors.waveformLow
            drawRoundRect(
                color = color,
                alpha = if ((i + 0.5f) / count <= progress) 1f else PENDING_ALPHA,
                topLeft = Offset(i * step, (size.height - height) / 2),
                size = Size(bar.toPx(), height),
                cornerRadius = CornerRadius(bar.toPx() / 2),
            )
        }
        drawRect(head, Offset((size.width * progress - 1).coerceIn(0f, size.width - 2), 0f), Size(2f, size.height))
    }
}

internal data class WaveformBar(val height: Float, val low: Float, val mid: Float, val high: Float) {
    /** Mixed by how much each band weighs, squared so that the strongest shows. */
    fun color(low: Color, mid: Color, high: Color): Color {
        val (l, m, h) = listOf(this.low, this.mid, this.high).map { it * it }
        val total = l + m + h
        if (total <= 0f) return low
        return Color(
            red = (low.red * l + mid.red * m + high.red * h) / total,
            green = (low.green * l + mid.green * m + high.green * h) / total,
            blue = (low.blue * l + mid.blue * m + high.blue * h) / total,
        )
    }
}

/** Above 1, what is quiet looks quieter: modern masters are loud throughout, and their breakdowns hardly dip. */
private const val CONTRAST = 1.6f

/** [count] bars out of the waveform's columns, the tallest filling the height: a quiet master is still readable. */
internal fun bars(waveform: Waveform, count: Int): List<WaveformBar> {
    val columns = waveform.height.size
    val peak = waveform.height.max().coerceAtLeast(MIN_HEIGHT)
    return List(count) { i ->
        val from = i * columns / count
        val range = from until ((i + 1) * columns / count).coerceIn(from + 1, columns)
        fun List<Float>.mean() = range.sumOf { this[it].toDouble() }.toFloat() / range.count()
        WaveformBar(
            height = (range.maxOf { waveform.height[it] } / peak).pow(CONTRAST),
            low = waveform.low.mean(),
            mid = waveform.mid.mean(),
            high = waveform.high.mean(),
        )
    }
}

internal val previewWaveform = List(400) { i ->
    val section = if (i in 60..130 || i in 200..330) 1f else 0.45f
    section * (0.65f + 0.35f * sin(i * PI / 7).toFloat())
}.let { height -> Waveform(height, height, height.map { 0.4f }, height.map { 0.3f - it / 4 }) }

@Preview
@Composable
private fun WaveformPreview() {
    BvTheme { Surface { BvWaveform(remember { previewWaveform }, 0.4f, "", "", {}, {}) } }
}
