package com.beatvault.app.ui.dj

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The DJ mode's own colours: black, with magenta for deck A and violet for deck B. */
object DjColors {
    val background = Color(0xFF050407)
    val panel = Color(0xFF110E16)
    val raised = Color(0xFF1C1724)
    val line = Color(0xFF3A3346)
    val text = Color(0xFFEDE7F3)
    val dim = Color(0xFF9A90A6)
    val deckA = Color(0xFFE040FB)
    val deckB = Color(0xFF8C6CFF)
    val play = Color(0xFF3DDC84)
    val cue = Color(0xFFFFB74D)

    fun deck(deck: Int) = if (deck == 0) deckA else deckB
}

/**
 * A knob, turned by dragging up or down. [centered] ones (EQ, filter) mark from the middle,
 * where a double tap takes them back.
 */
@Composable
fun DjKnob(
    value: Float,
    onValue: (Float) -> Unit,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
    size: Dp = 34.dp,
) {
    val current by rememberUpdatedState(value)
    val set by rememberUpdatedState(onValue)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(size)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                    setProgress {
                        onValue(it.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { set(if (centered) 0.5f else 1f) })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        set((current - drag.y / (KNOB_TRAVEL.toPx()) + drag.x / (KNOB_TRAVEL.toPx() * 2)).coerceIn(0f, 1f))
                    }
                },
        ) {
            val stroke = 3.dp.toPx()
            val r = this.size.minDimension / 2 - stroke
            val c = Offset(this.size.width / 2, this.size.height / 2)
            drawCircle(DjColors.raised, r, c)
            val start = 135f
            drawArc(DjColors.line, start, 270f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(stroke, cap = StrokeCap.Round))
            val from = if (centered) 270f else start
            val to = start + 270f * value
            drawArc(color, minOf(from, to), kotlin.math.abs(to - from), false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(stroke, cap = StrokeCap.Round))
            val angle = to / 180f * PI
            val tip = Offset(c.x + (r * 0.8f * cos(angle)).toFloat(), c.y + (r * 0.8f * sin(angle)).toFloat())
            drawLine(DjColors.text, c, tip, 2.dp.toPx(), StrokeCap.Round)
        }
        Text(label, color = DjColors.dim, fontSize = 9.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A fader. Vertical ones go up for more; [horizontal] is the crossfader, A on the left. */
@Composable
fun DjFader(
    value: Float,
    onValue: (Float) -> Unit,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    /** Where a double tap takes it back. */
    rest: Float = if (horizontal) 0.5f else 1f,
    /** Higher on screen is less: the tempo, as on Pioneer's players. */
    inverted: Boolean = false,
) {
    val current by rememberUpdatedState(value)
    val set by rememberUpdatedState(onValue)
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress {
                    onValue(it.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { set(rest) }) }
            .pointerInput(horizontal, inverted) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val length = (if (horizontal) size.width else size.height).toFloat() - THUMB.toPx()
                    val moved = if (horizontal) drag.x else -drag.y
                    val sign = if (inverted) -1 else 1
                    set((current + sign * moved / length).coerceIn(0f, 1f))
                }
            },
    ) {
        val thumb = THUMB.toPx()
        val shown = if (inverted) 1 - value else value
        if (horizontal) {
            val y = size.height / 2
            drawLine(DjColors.line, Offset(thumb / 2, y), Offset(size.width - thumb / 2, y), 3.dp.toPx(), StrokeCap.Round)
            drawLine(DjColors.dim, Offset(size.width / 2, y - 6.dp.toPx()), Offset(size.width / 2, y + 6.dp.toPx()), 1.dp.toPx())
            val x = thumb / 2 + (size.width - thumb) * shown
            drawRoundRect(DjColors.text, Offset(x - thumb / 4, y - size.height * 0.4f), Size(thumb / 2, size.height * 0.8f), CornerRadius(3.dp.toPx()))
            drawLine(color, Offset(x, y - size.height * 0.3f), Offset(x, y + size.height * 0.3f), 2.dp.toPx())
        } else {
            val x = size.width / 2
            drawLine(DjColors.line, Offset(x, thumb / 2), Offset(x, size.height - thumb / 2), 3.dp.toPx(), StrokeCap.Round)
            val y = size.height - thumb / 2 - (size.height - thumb) * shown
            drawLine(color, Offset(x, size.height - thumb / 2), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
            drawRoundRect(DjColors.text, Offset(x - size.width * 0.4f, y - thumb / 4), Size(size.width * 0.8f, thumb / 2), CornerRadius(3.dp.toPx()))
            drawLine(color, Offset(x - size.width * 0.3f, y), Offset(x + size.width * 0.3f, y), 2.dp.toPx())
        }
    }
}

/** A square button that lights up as the controller's does. */
@Composable
fun DjButton(
    text: String,
    lit: Boolean,
    color: Color,
    onPress: (down: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String = text,
) {
    val press by rememberUpdatedState(onPress)
    Box(
        modifier
            .background(if (lit) color.copy(alpha = 0.22f) else DjColors.raised, RoundedCornerShape(6.dp))
            .border(1.5.dp, if (lit) color else DjColors.line, RoundedCornerShape(6.dp))
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    press(true)
                    tryAwaitRelease()
                    press(false)
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (lit) color else DjColors.text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun DjSpacer() = Box(Modifier.size(4.dp))

internal val KNOB_TRAVEL = 120.dp
internal val THUMB = 18.dp
internal val ColumnGap = Arrangement.spacedBy(4.dp)
