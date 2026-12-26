package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.dj.ColorFx
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.DjInput
import com.beatvault.app.dj.PadMode
import com.beatvault.app.dj.Routing
import com.beatvault.app.ui.dj.DjActions
import com.beatvault.app.ui.dj.DjPanel
import com.beatvault.app.ui.dj.DjScreen
import com.beatvault.app.ui.dj.DjTags
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** The DJ mode's screen (Robolectric), sideways as a phone on the table. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w915dp-h412dp-land")
class DjScreenTest {
    @get:Rule val compose = createComposeRule()

    private val track = Track("abc123", "Mi canción", Instant.EPOCH, 300.0, 124.0, 320, 1L, "mp3", AnalysisStatus.Analyzed)
    private val live = DjEngine.Live(0.0, 300_000.0, false, false, 0.0, 0.0, 0.1, 124.0, false, 1f, false)
    private val panel = DjPanel(
        decks = listOf(live, live),
        volume = listOf(1f, 1f),
        high = listOf(0.5f, 0.5f),
        mid = listOf(0.5f, 0.5f),
        low = listOf(0.5f, 0.5f),
        filter = listOf(0.5f, 0.5f),
        crossfader = 0.5f,
        headphonesMaster = false,
    )

    @Test
    fun loadsFromTheLibraryAndPlays() {
        val loads = mutableListOf<Pair<Int, String>>()
        val inputs = mutableListOf<DjInput>()
        val routes = mutableListOf<Routing>()
        val sources = mutableListOf<String?>()
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(running = true, controller = "«DDJ-200» (USB)"),
                    panel = panel,
                    position = { 0.0 },
                    tracks = listOf(track),
                    query = "",
                    playlists = listOf(com.beatvault.core.library.Playlist("p1", "Warm up", 3)),
                    actions = DjActions(
                        onLoad = { d, t -> loads += d to t.hash },
                        onInput = { inputs += it },
                        onRouting = { routes += it },
                        onSource = { sources += it },
                    ),
                )
            }
        }
        compose.onNodeWithTag(DjTags.SCREEN).assertIsDisplayed()
        compose.onNodeWithText("DDJ-200").assertIsDisplayed()
        // With both decks empty, the library is open, with the playlists beside it.
        compose.onNodeWithText("Warm up").performClick()
        compose.onNodeWithText("Toda la música").performClick()
        assertEquals(listOf("p1", null), sources)
        compose.onNodeWithContentDescription("Cargar «Mi canción» en el deck B").performClick()
        assertEquals(listOf(1 to "abc123"), loads)
        compose.onNodeWithText("Cascos izq.").performClick()
        assertEquals(listOf(Routing.Split), routes)
        compose.onNodeWithTag(DjTags.LIBRARY).performTouchInput {
            down(center)
            up()
        }
        compose.onNodeWithContentDescription("Cargar «Mi canción» en el deck A").assertIsDisplayed()
        assertTrue(inputs.isEmpty())
    }

    @Test
    fun withoutAControllerTheScreenIsTheController() {
        val inputs = mutableListOf<DjInput>()
        val modes = mutableListOf<Pair<Int, PadMode>>()
        val colors = mutableListOf<ColorFx>()
        val quantize = mutableListOf<Boolean>()
        val loaded = DjEngine.DeckInfo(track = track)
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(running = true, decks = listOf(loaded, loaded), padModes = listOf(PadMode.Loop, PadMode.Jump)),
                    panel = panel.copy(decks = listOf(live.copy(loopBeats = 4.0, loop = 0.0..2_000.0), live)),
                    position = { 0.0 },
                    tracks = emptyList(),
                    query = "",
                    actions = DjActions(
                        onInput = { inputs += it },
                        onPadMode = { d, m -> modes += d to m },
                        onColorFx = { colors += it },
                        onQuantize = { quantize += it },
                    ),
                )
            }
        }
        compose.onNodeWithText("Solo pantalla").assertIsDisplayed()
        // Deck A's pads are loops, B's jumps: as the controller's pads would be.
        compose.onNodeWithContentDescription("Bucle de 4 beats").assertIsDisplayed()
        compose.onNodeWithText("BUCLE 4").assertIsDisplayed()
        compose.onNodeWithContentDescription("Saltar 16 beats adelante").assertIsDisplayed()
        compose.onNodeWithTag(DjTags.pad(1, 5)).performTouchInput {
            down(center)
            up()
        }
        assertEquals(listOf(DjInput.Pad(1, 5, shift = false, down = true), DjInput.Pad(1, 5, shift = false, down = false)), inputs)
        inputs.clear()
        // Shift on the screen stays on for one press: then a loop pad is a roll.
        compose.onNodeWithTag(DjTags.shift(0)).performTouchInput {
            down(center)
            up()
        }
        compose.onNodeWithContentDescription("Roll de 1 beats mientras lo tocas").assertIsDisplayed()
        compose.onNodeWithTag(DjTags.pad(0, 2)).performTouchInput {
            down(center)
            up()
        }
        assertEquals(listOf(DjInput.Pad(0, 2, shift = true, down = true), DjInput.Pad(0, 2, shift = true, down = false)), inputs)
        compose.onNodeWithContentDescription("Bucle de 1 beats").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pads del deck A: FX").performClick()
        assertEquals(listOf(0 to PadMode.Fx), modes)
        compose.onNodeWithText("Espacio").performClick()
        assertEquals(listOf(ColorFx.Space), colors)
        compose.onNodeWithTag(DjTags.QUANTIZE).performClick()
        assertEquals(listOf(false), quantize)
    }
}
