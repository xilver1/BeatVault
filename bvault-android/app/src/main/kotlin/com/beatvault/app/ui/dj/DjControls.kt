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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import android.view.HapticFeedbackConstants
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

    /** The pad modes', as rekordbox gives each its own: loops orange, jumps cyan. */
    val loop = Color(0xFFFFB74D)
    val jump = Color(0xFF4DD0E1)

    /** Where the controller's fader is when the screen's is somewhere else. */
    val ghost = Color(0xFFFFE082)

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
    /** Where the controller's knob is, while it waits to be picked up. */
    ghost: Float? = null,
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
            if (ghost != null) {
                val at = (start + 270f * ghost) / 180f * PI
                drawCircle(DjColors.ghost, 2.5.dp.toPx(), Offset(c.x + (r * cos(at)).toFloat(), c.y + (r * sin(at)).toFloat()))
            }
        }
        Text(label, color = DjColors.dim, fontSize = 8.5.sp, lineHeight = 9.sp, maxLines = 1, textAlign = TextAlign.Center)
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
    /** Where the controller's fader is, while it waits to be picked up. */
    ghost: Float? = null,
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
        val ghostShown = ghost?.let { if (inverted) 1 - it else it }
        val outline = Stroke(1.5.dp.toPx())
        if (horizontal) {
            val y = size.height / 2
            drawLine(DjColors.line, Offset(thumb / 2, y), Offset(size.width - thumb / 2, y), 3.dp.toPx(), StrokeCap.Round)
            drawLine(DjColors.dim, Offset(size.width / 2, y - 6.dp.toPx()), Offset(size.width / 2, y + 6.dp.toPx()), 1.dp.toPx())
            val x = thumb / 2 + (size.width - thumb) * shown
            if (ghostShown != null) {
                val gx = thumb / 2 + (size.width - thumb) * ghostShown
                drawRoundRect(DjColors.ghost, Offset(gx - thumb / 4, y - size.height * 0.4f), Size(thumb / 2, size.height * 0.8f), CornerRadius(3.dp.toPx()), style = outline)
            }
            drawRoundRect(DjColors.text, Offset(x - thumb / 4, y - size.height * 0.4f), Size(thumb / 2, size.height * 0.8f), CornerRadius(3.dp.toPx()))
            drawLine(color, Offset(x, y - size.height * 0.3f), Offset(x, y + size.height * 0.3f), 2.dp.toPx())
        } else {
            val x = size.width / 2
            drawLine(DjColors.line, Offset(x, thumb / 2), Offset(x, size.height - thumb / 2), 3.dp.toPx(), StrokeCap.Round)
            val y = size.height - thumb / 2 - (size.height - thumb) * shown
            drawLine(color, Offset(x, size.height - thumb / 2), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
            if (ghostShown != null) {
                val gy = size.height - thumb / 2 - (size.height - thumb) * ghostShown
                drawRoundRect(DjColors.ghost, Offset(x - size.width * 0.4f, gy - thumb / 4), Size(size.width * 0.8f, thumb / 2), CornerRadius(3.dp.toPx()), style = outline)
            }
            drawRoundRect(DjColors.text, Offset(x - size.width * 0.4f, y - thumb / 4), Size(size.width * 0.8f, thumb / 2), CornerRadius(3.dp.toPx()))
            drawLine(color, Offset(x - size.width * 0.3f, y), Offset(x + size.width * 0.3f, y), 2.dp.toPx())
        }
    }
}

/**
 * A button that lights up as the controller's does, and reports both press and release: a
 * finger on it is a finger on the controller's. A light buzz says it was pressed.
 */
@Composable
fun DjButton(
    text: String,
    lit: Boolean,
    color: Color,
    onPress: (down: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String = text,
    /** A second, smaller line: what Shift makes of it, a hot cue's colour name… */
    sub: String? = null,
    /** Filled with [color] when lit, as a hot cue pad; otherwise only tinted. */
    solid: Boolean = false,
    /** Shown in [color] even when off: a set hot cue, dim. */
    tinted: Boolean = false,
    fontSize: TextUnit = 13.sp,
) {
    val press by rememberUpdatedState(onPress)
    val view = LocalView.current
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        lit && solid -> color
        lit -> color.copy(alpha = 0.25f)
        tinted -> color.copy(alpha = 0.12f)
        else -> DjColors.raised
    }
    val textColor = when {
        lit && solid -> DjColors.background
        lit || tinted -> color
        else -> DjColors.text
    }
    Box(
        modifier
            .background(background, shape)
            .border(1.5.dp, if (lit || tinted) color else DjColors.line, shape)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    press(true)
                    tryAwaitRelease()
                    press(false)
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Tight lines: a second one still fits in a short button, as Sync's.
            Text(text, color = textColor, fontSize = fontSize, lineHeight = fontSize * 1.15f, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (sub != null) Text(sub, color = textColor.copy(alpha = 0.75f), fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1)
        }
    }
}

@Composable
fun DjSpacer() = Box(Modifier.size(4.dp))

internal val KNOB_TRAVEL = 120.dp
internal val THUMB = 18.dp
internal val ColumnGap = Arrangement.spacedBy(4.dp)
