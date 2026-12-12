package com.beatvault.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.playback.PlaybackProblem
import com.beatvault.app.playback.PlayerState
import com.beatvault.app.playback.RepeatMode
import com.beatvault.app.playing
import com.beatvault.app.ui.components.WaveformBar
import com.beatvault.app.ui.components.bars
import com.beatvault.app.ui.player.MiniPlayer
import com.beatvault.app.ui.player.PlayerActions
import com.beatvault.app.ui.player.PlayerScreen
import com.beatvault.app.ui.player.PlayerTags
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.player.Waveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.pow

/** Milestone M5: the mini player and the full one (Robolectric). */
@RunWith(AndroidJUnit4::class)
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
        val waveform = compose.onNodeWithTag(PlayerTags.WAVEFORM)
        waveform.performTouchInput {
            down(Offset(width * 0.25f, centerY))
            moveTo(Offset(width * 0.5f, centerY))
        }
        compose.onNodeWithText("3:00").assertIsDisplayed()
        assertTrue(seeks.isEmpty())
        waveform.performTouchInput { up() }
        assertEquals(listOf(0.5f), seeks)
        // The player hasn't obeyed yet: it stays where it was let go.
        compose.onNodeWithText("3:00").assertIsDisplayed()

        waveform.performTouchInput { down(Offset(width * 0.75f, centerY)); up() }
        assertEquals(0.75f, seeks.last(), 0.01f)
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

    @Test
    fun barsKeepPeaksAndFillTheHeight() {
        val zeros = List(4) { 0f }
        val waveform = Waveform(listOf(0.1f, 0.5f, 0.2f, 0.2f), listOf(0f, 1f, 0f, 0f), zeros, zeros)
        assertEquals(listOf(WaveformBar(1f, 0.5f, 0f, 0f), WaveformBar(0.4f.pow(1.6f), 0f, 0f, 0f)), bars(waveform, 2))
        assertEquals("more bars than columns", 10, bars(waveform, 10).size)
        assertEquals(1f, bars(Waveform(zeros, zeros, zeros, zeros), 2).size / 2f) // silence

        assertEquals(Color.Red, WaveformBar(1f, 0.8f, 0f, 0f).color(Color.Red, Color.Green, Color.Blue))
        assertEquals(Color.Red, WaveformBar(1f, 0f, 0f, 0f).color(Color.Red, Color.Green, Color.Blue))
    }
}
