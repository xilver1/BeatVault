package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.up
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.beatvault.app.dj.Deck
import com.beatvault.app.dj.MusicalKey
import androidx.compose.ui.test.assertTextEquals
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.dj.ColorFx
import com.beatvault.app.dj.DjEngine
import com.beatvault.app.dj.DjInput
import com.beatvault.app.dj.PadMode
import com.beatvault.app.dj.Routing
import com.beatvault.app.ui.dj.DJ_FINE_BUBBLE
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

    @Test
    fun thePlatterTabPutsAPlatterWhereThePadsAre() {
        val inputs = mutableListOf<DjInput>()
        val loaded = DjEngine.DeckInfo(track = track)
        val playing = live.copy(playing = true, phaseMs = 23.0)
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(running = true, decks = listOf(loaded, loaded)),
                    panel = panel.copy(decks = listOf(playing, playing.copy(synced = true, offsetMs = 12.0))),
                    position = { 0.0 },
                    tracks = emptyList(),
                    query = "",
                    actions = DjActions(onInput = { inputs += it }),
                )
            }
        }
        // What the ear set under sync shows under its button.
        compose.onNodeWithContentDescription("Sync, con este deck +12 ms sobre los golpes del otro").assertIsDisplayed()
        compose.onNodeWithTag(DjTags.platterTab(0)).performClick()
        compose.onNodeWithTag(DjTags.pad(0, 0)).assertDoesNotExist()
        compose.onNodeWithTag(DjTags.pad(1, 0)).assertIsDisplayed()
        // Both play, A's beats ahead of B's: the middle says which way to go.
        compose.onNodeWithText("+23 ms · frena").assertIsDisplayed()
        // A quarter turn clockwise on the ring: a nudge forward, as the controller's ring.
        compose.onNodeWithTag(DjTags.platter(0)).performTouchInput { quarterTurn(center, minOf(width, height) / 2f * 0.85f) }
        val nudged = inputs.filterIsInstance<DjInput.Nudge>().sumOf { it.ticks }
        assertTrue("nudged $nudged", abs(nudged - Deck.TICKS_PER_REV / 4) < Deck.TICKS_PER_REV / 4 * 0.1)
        assertTrue(inputs.none { it is DjInput.Touch })
        inputs.clear()
        // On the top: the record held, and a quarter of a turn of it.
        compose.onNodeWithTag(DjTags.platter(0)).performTouchInput { quarterTurn(center, minOf(width, height) / 2f * 0.4f) }
        assertEquals(DjInput.Touch(0, true), inputs.first())
        assertEquals(DjInput.Touch(0, false), inputs.last())
        val seconds = inputs.filterIsInstance<DjInput.Drag>().sumOf { it.seconds }
        assertEquals(0.25 / Deck.REVS_PER_S, seconds, 0.02)
        // Back to the pads.
        compose.onNodeWithContentDescription("Pads del deck A: Cues").performClick()
        compose.onNodeWithTag(DjTags.pad(0, 0)).assertIsDisplayed()
    }

    @Test
    fun theTempoFaderHeldStillGoesFine() {
        val levels = mutableListOf<Float>()
        val loaded = DjEngine.DeckInfo(track = track)
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(running = true, decks = listOf(loaded, loaded)),
                    panel = panel,
                    position = { 0.0 },
                    tracks = emptyList(),
                    query = "",
                    actions = DjActions(onLevel = { control, deck, value -> if (control == DjInput.Control.Tempo && deck == 0) levels += value }),
                )
            }
        }
        val fader = compose.onAllNodesWithContentDescription("Tempo")[0]
        // A drag at once: past the slop, then a step of the whole travel. (The screen's state
        // doesn't move here, so each value is the middle and that step alone.)
        fader.performTouchInput {
            down(center)
            moveBy(Offset(0f, -30f))
            moveBy(Offset(0f, -6f))
            up()
        }
        val coarse = 0.5f - levels.last()
        levels.clear()
        // Held still first: it says so, and the same drag moves a tenth as much.
        fader.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("FINO").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("FINO").assertIsDisplayed()
        // And a magnifying bubble beside it.
        compose.onNodeWithTag(DJ_FINE_BUBBLE).assertExists()
        fader.performTouchInput {
            moveBy(Offset(0f, -6f))
            up()
        }
        val fine = 0.5f - levels.last()
        assertTrue("coarse $coarse", coarse > 0.02f)
        assertEquals(coarse * 0.1f, fine, coarse * 0.02f)
        compose.onNodeWithText("FINO").assertDoesNotExist()
        compose.onNodeWithTag(DJ_FINE_BUBBLE).assertDoesNotExist()
    }

    @Test
    fun theKeyShowsAsItSoundsAndTheKeyLockSwitches() {
        val inputs = mutableListOf<DjInput>()
        var lock by mutableStateOf(listOf(true, false))
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(
                        running = true,
                        keyLock = lock,
                        decks = listOf(
                            DjEngine.DeckInfo(track = track, key = MusicalKey(9, true)), // Am, 8A
                            DjEngine.DeckInfo(track = track, key = MusicalKey(7, true)), // Gm, 6A
                        ),
                    ),
                    panel = panel.copy(decks = listOf(panel.decks[0], panel.decks[1].copy(pitch = 0.06))),
                    position = { 0.0 },
                    tracks = null,
                    query = "",
                    actions = DjActions(onInput = { inputs += it }),
                )
            }
        }
        // B without key lock at +6 %: a semitone up, G#m, 1A: no match for Am.
        compose.onNodeWithTag(DjTags.key(1)).assertTextEquals("1A G#m")
        compose.onNodeWithContentDescription("Suena en Am (8A)").assertExists()
        compose.onNodeWithTag(DjTags.keyLock(1)).performClick()
        assertEquals(listOf<DjInput>(DjInput.KeyLock(1)), inputs)
        // With key lock, B is back to Gm, 6A: two steps from 8A, still no match.
        lock = listOf(true, true)
        compose.onNodeWithTag(DjTags.key(1)).assertTextEquals("6A Gm")
        assertEquals(2, compose.onAllNodesWithContentDescription("Key lock puesto: el tempo cambia sin cambiar la tonalidad").fetchSemanticsNodes().size)
    }

    @Test
    fun recordingShowsTheTimeAndStops() {
        var records = 0
        var since by mutableStateOf<Long?>(null)
        compose.setContent {
            BvTheme {
                DjScreen(
                    state = DjEngine.State(running = true, recordingSince = since),
                    panel = panel,
                    position = { 0.0 },
                    tracks = null,
                    query = "",
                    actions = DjActions(onRecord = { records++ }),
                )
            }
        }
        compose.onNodeWithContentDescription("Grabar la sesión").performClick()
        assertEquals(1, records)
        since = System.currentTimeMillis() - 65_000
        compose.onNodeWithText("1:05").assertIsDisplayed()
        compose.onNodeWithContentDescription("Parar y guardar la grabación").performClick()
        assertEquals(2, records)
    }

    /** From the right of [center], a quarter of a circle clockwise, as the screen's y goes down. */
    private fun androidx.compose.ui.test.TouchInjectionScope.quarterTurn(center: Offset, radius: Float) {
        down(center + Offset(radius, 0f))
        for (i in 1..12) {
            val a = i * PI / 2 / 12
            moveTo(center + Offset((radius * cos(a)).toFloat(), (radius * sin(a)).toFloat()))
        }
        up()
    }
}
