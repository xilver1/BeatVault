package com.beatvault.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.DoubleState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.playback.PlaybackProblem
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.RepeatMode
import com.beatvault.app.playing
import com.beatvault.app.ui.components.SteadyClock
import com.beatvault.app.ui.components.rememberSteadyPosition
import com.beatvault.app.ui.components.mix
import com.beatvault.app.ui.components.overview
import com.beatvault.app.ui.player.MarksActions
import com.beatvault.app.ui.player.MarksState
import com.beatvault.app.ui.player.MiniPlayer
import com.beatvault.app.ui.player.PlayerActions
import com.beatvault.app.ui.player.PlayerScreen
import com.beatvault.app.ui.player.PlayerTags
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.Marks
import com.beatvault.core.marks.TrackMarks
import com.beatvault.core.player.Waveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Milestone M5: the mini player and the full one (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h860dp")
class PlayerScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun player(state: PlayerState, positionMs: Long = 0, actions: PlayerActions = PlayerActions()) = compose.setContent {
        BvTheme { PlayerScreen(state, positionMs, null, listOf(Playlist("p", "Techno", 2)), actions) }
    }

    private fun hasState(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun theMiniPlayerAppearsWithTheMusicAndOpensTheFullOne() {
        var state by mutableStateOf(PlayerState())
        var opened = 0
        var toggled = 0
        compose.setContent { BvTheme { MiniPlayer(state, 0, { opened++ }, { toggled++ }, {}) } }
        compose.onNodeWithTag(PlayerTags.MINI).assertDoesNotExist()

        state = playing("a")
        compose.onNodeWithText("Track a").performClick()
        compose.onNodeWithText("128 BPM · 6:00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pausar").performClick()
        assertEquals(1 to 1, opened to toggled)

        state = state.copy(isPlaying = false, hasNext = false, problem = PlaybackProblem.Network)
        compose.onNodeWithText("Sin conexión", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Reproducir").assertIsDisplayed()
        compose.onNodeWithContentDescription("Siguiente").assertDoesNotExist()
    }

    @Test
    fun showsWhereTheTrackIs() {
        player(playing("a", index = 2, queueSize = 14).copy(repeat = RepeatMode.One), positionMs = 90_000)
        compose.onNodeWithText("3 de 14").assertIsDisplayed()
        compose.onNodeWithText("128").assertIsDisplayed()
        compose.onNodeWithText("1:30").assertIsDisplayed()
        compose.onNodeWithTag(PlayerTags.WAVEFORM).assert(hasState("1:30 de 6:00"))
        compose.onNodeWithContentDescription("Repetir").assert(hasState("Esta pista"))
        compose.onNodeWithContentDescription("Orden aleatorio").assert(hasState("Desactivado"))
    }

    @Test
    fun draggingPreviewsTheTimeAndSeeksOnceLifted() {
        val seeks = mutableListOf<Float>()
        player(playing("a"), actions = PlayerActions(onSeek = { seeks += it }))
        // Four lines, of a minute and a half each.
        val waveform = compose.onNodeWithTag(PlayerTags.WAVEFORM)
        waveform.performTouchInput {
            down(Offset(width * 0.25f, height * 0.4f))
            moveTo(Offset(width * 0.5f, height * 0.4f))
            moveTo(Offset(width * 0.5f, height * 0.52f)) // a little out of its line, and still on it
        }
        compose.onNodeWithText("2:15").assertIsDisplayed()
        assertTrue(seeks.isEmpty())
        waveform.performTouchInput { up() }
        assertEquals(listOf(0.375f), seeks)
        // The player hasn't obeyed yet: it stays where it was let go.
        compose.onNodeWithText("2:15").assertIsDisplayed()

        waveform.performTouchInput { down(Offset(width * 0.5f, height - 1f)); up() }
        assertEquals(0.875f, seeks.last(), 0.01f)
    }

    @Test
    fun talkBackCanSeekToo() {
        val seeks = mutableListOf<Float>()
        player(playing("a"), actions = PlayerActions(onSeek = { seeks += it }))
        compose.onNodeWithTag(PlayerTags.WAVEFORM).performSemanticsAction(SemanticsActions.SetProgress) { it(0.1f) }
        assertEquals(listOf(0.1f), seeks)
    }

    @Test
    fun addsTheTrackToAPlaylistAndExplainsProblems() {
        var chosen = ""
        player(
            playing("a").copy(hasNext = false, problem = PlaybackProblem.Unplayable),
            actions = PlayerActions(onAddTo = { chosen = it }),
        )
        compose.onNodeWithText("Android no puede reproducir este archivo.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Siguiente").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Añadir a una playlist").performClick()
        compose.onNodeWithText("Techno").performClick()
        assertEquals("Techno", chosen)
    }

    // ---- milestones M19 and M20

    private val grid = Grid(120.0, 0.0)
    private val drop = Cue(2, 60_000.0, 0x2A, "Drop")

    private fun workbench(actions: MarksActions = MarksActions(), track: TrackMarks? = TrackMarks(Marks(cues = listOf(drop)), grid)) {
        compose.setContent {
            BvTheme {
                PlayerScreen(playing("a").copy(isPlaying = false), 60_500, null, emptyList(), PlayerActions(), MarksState(track, canUndo = true), actions)
            }
        }
    }

    @Test
    fun theScrollingWaveformIsDraggedUnderTheNeedle() {
        val seeks = mutableListOf<Double>()
        workbench(MarksActions(position = { 60_500.0 }, onSeekTo = { seeks += it }))
        compose.onNodeWithTag(PlayerTags.SCROLLING_WAVEFORM).assertDoesNotExist()
        compose.onNodeWithText("Ampliada").performClick()
        compose.onNodeWithText("Compás 31.2").assertIsDisplayed()
        val waveform = compose.onNodeWithTag(PlayerTags.SCROLLING_WAVEFORM).assert(hasState("1:00 de 6:00"))
        waveform.performTouchInput {
            down(center)
            moveBy(Offset(75.dp.toPx(), 0f)) // a second, to the right: back
        }
        compose.onNodeWithText("0:59.5").assertIsDisplayed()
        assertTrue(seeks.isEmpty())
        waveform.performTouchInput { up() }
        assertEquals(59_500.0, seeks.single(), 20.0)
        // Up and down is not for it.
        waveform.performTouchInput { down(center); moveBy(Offset(0f, 80.dp.toPx())); up() }
        assertEquals(1, seeks.size)
    }

    @Test
    fun hotCuesAreSetReachedAndChanged() {
        val done = mutableListOf<Any>()
        workbench(MarksActions(onCue = { done += it }, onChangeCue = { slot, color, name -> done += Triple(slot, color, name) }, onUndo = { done += "undo" }))
        compose.onNodeWithText("Ampliada").performClick()
        compose.onNodeWithContentDescription("Poner el cue A aquí").performScrollTo().performClick()
        val pad = compose.onNodeWithContentDescription("Cue B, 1:00.0, Drop")
        pad.performScrollTo().performClick()
        compose.onNodeWithContentDescription("Deshacer").performClick()
        assertEquals(listOf<Any>(1, 2, "undo"), done)

        done.clear()
        pad.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText("Cue B · 1:00.0").assertIsDisplayed()
        compose.onNodeWithContentDescription("Color 1").performScrollTo().performClick()
        assertEquals(listOf<Any>(Triple(2, 0x31, "Drop")), done)
    }

    // With more room, the simulated text field of the dialog never rests.
    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun theGridIsPlacedAndItsTempoWritten() {
        val done = mutableListOf<Any>()
        workbench(MarksActions(onDownbeatHere = { done += "1" }, onDownbeatAlsoHere = { done += "another" }, onShiftGrid = { done += it }, onTempo = { done += it }))
        compose.onNodeWithText("Ampliada").performClick()
        compose.onNodeWithText("Beatgrid").performScrollTo().performClick()
        compose.onNodeWithText("Aquí va el 1").performScrollTo().performClick()
        compose.onNodeWithText("Aquí también va un 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Rejilla 10 ms antes").performScrollTo().performClick()
        compose.onNodeWithText("Volver al del análisis").assertDoesNotExist() // it is the analysis'
        compose.onNodeWithContentDescription("Tempo: 120", substring = true).performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("700")
        compose.onNodeWithText("Guardar").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("127,5")
        compose.onNodeWithText("Guardar").performClick()
        assertEquals(listOf<Any>("1", "another", -10.0, 127.5), done)
    }

    @Test
    fun withoutAnAnalysisOrAConnectionItSaysSo() {
        workbench(track = null)
        compose.onNodeWithText("Ampliada").performClick()
        compose.onNodeWithText("hace falta conexión", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun lyingDownEverythingFitsAroundTheScrollingWaveform() {
        val jumps = mutableListOf<Int>()
        workbench(MarksActions(onJump = { jumps += it }))
        compose.onNodeWithTag(PlayerTags.SCROLLING_WAVEFORM).assertIsDisplayed().assertHeightIsAtLeast(90.dp)
        compose.onNodeWithContentDescription("Un compás atrás").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Un pulso adelante").assertIsDisplayed().performClick()
        assertEquals(listOf(-4, 1), jumps)
        compose.onNodeWithContentDescription("Poner el cue H aquí").assertIsDisplayed()
        compose.onNodeWithText("Entera").performClick()
        compose.onNodeWithTag(PlayerTags.WAVEFORM).assertIsDisplayed()
    }

    @Test
    fun theNeedleNeverGoesBackWhileThePlayerCorrectsItself() {
        val clock = SteadyClock(1_000.0)
        var last = clock.at(0, 1_000.0)
        for (frame in 1..600) {
            // Thirty milliseconds late for a third of the time.
            val now = clock.at(frame * 16L, 1_000.0 + frame * 16 - if (frame / 50 % 3 == 0) 30 else 0)
            assertEquals("frame $frame", 16.0, now - last, 0.6)
            last = now
        }
        last = clock.at(601 * 16L, 10_600.0)
        assertEquals("the same once is a correction", last + 16, clock.at(602 * 16L, 10_600.0), 0.6)
        last = (603..605).map { clock.at(it * 16L, 10_600.0) }.last()
        assertEquals("loading", last, clock.at(606 * 16L, 10_600.0), 0.0)
        assertEquals("elsewhere", 90_000.0, clock.at(607 * 16L, 90_000.0), 0.0)
    }

    @Test
    fun theWaveformMovesEvenlyWhileTheTimeOnScreenChanges() {
        compose.mainClock.autoAdvance = false
        val clock = compose.mainClock
        // Every two seconds, the player finds out that it was 40 ms off.
        fun real() = clock.currentTime + if (clock.currentTime / 2_000 % 2 == 1L) 40.0 else 0.0
        var resting by mutableStateOf(0.0)
        lateinit var position: DoubleState
        compose.setContent { position = rememberSteadyPosition(::real, true, resting, false) }
        repeat(20) { clock.advanceTimeByFrame() }
        var last = position.doubleValue
        for (frame in 1..500) {
            if (frame % 15 == 0) resting = real()
            clock.advanceTimeByFrame()
            assertEquals("frame $frame", 16.0, position.doubleValue - last, 1.0)
            last = position.doubleValue
        }
        assertEquals(real(), last, 45.0)
    }

    /** Columns of only bass, with these heights, from 0 to 31. */
    private fun waveform(vararg heights: Int) =
        Waveform(heights.flatMap { listOf((7 shl 5).toByte(), (it shl 2).toByte()) }.toByteArray())

    @Test
    fun theOverviewKeepsPeaksAndAverages() {
        val columns = overview(waveform(31, 0, 0, 0), 2)
        assertEquals(listOf(1f, 0f), columns.map { it.peak })
        assertEquals(listOf(0.5f, 0f), columns.map { it.average })
        assertEquals("more pixels than columns", 10, overview(waveform(31, 0, 0, 0), 10).size)

        val (red, green, blue) = Triple(Color.Red, Color.Green, Color.Blue)
        assertEquals(red, mix(7, 0, 0, red, green, blue))
        assertEquals(red, mix(0, 0, 0, red, green, blue)) // silence
        assertTrue("the strongest shows", mix(7, 3, 0, red, green, blue).red > 0.7f)
    }
}
