package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.lab.MidiStats
import com.beatvault.app.lab.Power
import com.beatvault.app.lab.Tone
import com.beatvault.app.lab.UsbEntry
import com.beatvault.app.ui.lab.LabActions
import com.beatvault.app.ui.lab.LabScreen
import com.beatvault.app.ui.lab.LabUiState
import com.beatvault.app.ui.theme.BvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** D0 of the DJ research: the laboratory screen (Robolectric). */
@RunWith(AndroidJUnit4::class)
class LabScreenTest {
    @get:Rule val compose = createComposeRule()

    private val state = LabUiState(
        power = Power(80, charging = false, plug = "ninguno", millivolts = 4_100, milliamps = -350, celsius = 31.5, thermal = "normal", headroom = 0.4f),
        usb = listOf(UsbEntry("/dev/bus/usb/001/002", 0x2b73, 0x0037, "DDJ-200", listOf("audio-control", "midi"))),
        midiDevices = listOf("«DDJ-200» (USB)"),
        lastMidi = "90 0B 7F  Play D1 ↓",
        controls = listOf(MidiStats.Control("Play D1", 2, "127", 0.0, 0.0, 0.0)),
    )

    private fun shows(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))
        compose.onNodeWithText(text, substring = true).assertIsDisplayed()
    }

    @Test
    fun showsWhatAndroidSeesAndLogsTheSteps() {
        val steps = mutableListOf<String>()
        val tones = mutableListOf<Tone>()
        compose.setContent {
            BvTheme { LabScreen(state, {}, LabActions(onStep = { key, _ -> steps += key }, onTone = { tones += it })) }
        }
        compose.onAllNodesWithText("Hecho")[1].performClick()
        assertEquals(listOf("E1.2"), steps)
        compose.onNodeWithText("E4 · MIDI").performClick()
        shows("Probar luces")
        shows("Salen 350 mA de la batería")
        shows("2b73:0037 DDJ-200 [audio-control,midi]")
        shows("Último: 90 0B 7F  Play D1 ↓")
        shows("Tono izq.")
        compose.onNodeWithText("Tono izq.").performClick()
        assertEquals(listOf(Tone.Left), tones)
    }
}
