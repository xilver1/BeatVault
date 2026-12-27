package com.beatvault.app.ui.dj

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.beatvault.app.R
import com.beatvault.app.dj.Deck
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.DjInput
import com.beatvault.app.ui.theme.BvTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A platter on the screen, as the controller's: the top, inside the ring, holds the record and
 * scratches it; the ring turns it a little faster or slower while it plays, to put its beats
 * on the other deck's. A turn is a turn of a record at 33⅓, as on the controller. In the middle,
 * the tempo, and how far the beats are from the other deck's while both play.
 */
@Composable
fun DjPlatter(
    deck: Int,
    live: DjEngine.Live,
    otherPlaying: Boolean,
    onInput: (DjInput) -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = DjColors.deck(deck)
    val input by rememberUpdatedState(onInput)
    val view = LocalView.current
    var held by remember { mutableStateOf(Hold.None) }
    // Where the record is: a mark goes round as it plays.
    val turned = (live.timeMs / 1000 * Deck.REVS_PER_S % 1.0) * 2 * PI
    val description = stringResource(R.string.dj_platter_description, DjEngine.deckName(deck))
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = description }
                    .pointerInput(deck) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val radius = min(size.width, size.height) / 2f
                            val top = (down.position - center).getDistance() < radius * TOP
                            held = if (top) Hold.Top else Hold.Ring
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (top) input(DjInput.Touch(deck, true))
                            var last = angleOf(down.position - center)
                            var ticks = 0.0
                            var clicked = 0.0
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    change.consume()
                                    val from = change.position - center
                                    // So near the middle, the angle means nothing.
                                    if (from.getDistance() < radius * DEAD) continue
                                    val angle = angleOf(from)
                                    var turn = angle - last
                                    if (turn > PI) turn -= 2 * PI
                                    if (turn < -PI) turn += 2 * PI
                                    last = angle
                                    val revs = turn / (2 * PI)
                                    if (top) {
                                        input(DjInput.Drag(deck, revs / Deck.REVS_PER_S))
                                    } else {
                                        // As the controller's ring: its steps, the part of one kept for the next.
                                        ticks += revs * Deck.TICKS_PER_REV
                                        val whole = ticks.toInt()
                                        ticks -= whole
                                        if (whole != 0) input(DjInput.Nudge(deck, whole))
                                    }
                                    // A light tick every few degrees, as a platter's feel.
                                    clicked += abs(revs)
                                    if (clicked >= CLICK_REVS) {
                                        clicked = 0.0
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                }
                            } finally {
                                if (top) input(DjInput.Touch(deck, false))
                                held = Hold.None
                            }
                        }
                    },
            ) {
                val radius = size.minDimension / 2
                val c = center
                val ringWidth = radius * (1 - TOP)
                // The ring, with its grip going round with the record.
                drawCircle(if (held == Hold.Ring) color.copy(alpha = 0.3f) else DjColors.raised, radius - ringWidth / 2, c, style = Stroke(ringWidth))
                for (i in 0 until GRIP) {
                    val a = turned + i * 2 * PI / GRIP
                    val inner = radius * (TOP + 0.04f)
                    val outer = radius * 0.96f
                    drawLine(
                        DjColors.line,
                        Offset(c.x + (inner * cos(a)).toFloat(), c.y + (inner * sin(a)).toFloat()),
                        Offset(c.x + (outer * cos(a)).toFloat(), c.y + (outer * sin(a)).toFloat()),
                        1.5f,
                    )
                }
                // The top, lit while it is held, and the mark where the record is.
                drawCircle(if (held == Hold.Top) color.copy(alpha = 0.22f) else DjColors.background, radius * TOP, c)
                drawCircle(color.copy(alpha = if (live.playing) 0.9f else 0.45f), radius * TOP, c, style = Stroke(2f))
                val a = turned - PI / 2
                drawLine(
                    color,
                    Offset(c.x + (radius * TOP * 0.72f * cos(a)).toFloat(), c.y + (radius * TOP * 0.72f * sin(a)).toFloat()),
                    Offset(c.x + (radius * TOP * 0.97f * cos(a)).toFloat(), c.y + (radius * TOP * 0.97f * sin(a)).toFloat()),
                    4f,
                    StrokeCap.Round,
                )
            }
            Middle(live, otherPlaying)
        }
        Text(stringResource(R.string.dj_platter_top), color = DjColors.dim, fontSize = 8.5.sp, modifier = Modifier.align(Alignment.BottomStart))
        Text(stringResource(R.string.dj_platter_ring), color = DjColors.dim, fontSize = 8.5.sp, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

/** The tempo, the pitch, and the beats against the other deck's: as a player's middle. */
@Composable
private fun Middle(live: DjEngine.Live, otherPlaying: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val numbers = BvTheme.type.numericSmall
        Text(
            live.bpm?.let { stringResource(R.string.dj_platter_bpm, it) } ?: stringResource(R.string.dj_no_bpm),
            color = DjColors.text,
            style = numbers.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
        )
        Text(stringResource(R.string.dj_tempo_value, live.pitch * 100), color = DjColors.dim, style = numbers.copy(fontSize = 10.sp))
        val phase = live.phaseMs?.takeIf { live.playing && otherPlaying }?.roundToInt()
        if (phase != null) {
            val inPhase = abs(phase) <= IN_PHASE_MS
            Text(
                when {
                    inPhase -> stringResource(R.string.dj_phase_ok)
                    phase > 0 -> stringResource(R.string.dj_phase_ahead, phase)
                    else -> stringResource(R.string.dj_phase_behind, -phase)
                },
                color = if (inPhase) DjColors.play else DjColors.cue,
                style = numbers.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            )
        }
    }
}

private enum class Hold { None, Top, Ring }

/** Clockwise from the right, as the screen's y goes down: forward is clockwise. */
private fun angleOf(offset: Offset): Double = atan2(offset.y.toDouble(), offset.x.toDouble())

/** The top's share of the radius; the rest is the ring. */
private const val TOP = 0.68f
private const val DEAD = 0.12f
private const val GRIP = 24
private const val CLICK_REVS = 1.0 / 36

/** Beats this close sound together. */
private const val IN_PHASE_MS = 8
