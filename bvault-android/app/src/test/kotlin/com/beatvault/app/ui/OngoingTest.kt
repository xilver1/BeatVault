package com.beatvault.app.ui

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.Place
import com.beatvault.app.RequestedPlace
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.Corner
import com.beatvault.app.ui.ongoing.LocalCorner
import com.beatvault.app.ui.ongoing.Ongoing
import com.beatvault.app.ui.ongoing.OngoingTags
import com.beatvault.app.ui.ongoing.Showing
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Transfers
import com.beatvault.core.export.ExportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Milestone M22: what goes on, in the corner of every screen, and where the notifications lead. */
@RunWith(AndroidJUnit4::class)
class OngoingTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private var state by mutableStateOf(Ongoing())
    private var showing by mutableStateOf(Showing.Nothing)

    private fun show() = compose.setContent {
        val corner = Corner(state, { opened += "export" }, { opened += "downloads" }, { opened += "recent" })
        BvTheme { CompositionLocalProvider(LocalCorner provides corner) { BvFloating(showing) { Text("Own button") } } }
    }

    @Test
    fun eachSaysHowItGoesAndLeadsToItsScreen() {
        state = Ongoing(Transfers(active = 9, ready = 2, failed = 1), ExportStatus.Copying(450, 1_000))
        show()
        compose.onNodeWithText("Own button").assertIsDisplayed()
        compose.onNodeWithContentDescription("Descargas: 3 de 12").performClick()
        compose.onNodeWithContentDescription("Copiando al USB: 45 %").performClick()
        state = Ongoing(Transfers(ready = 10, failed = 2))
        compose.onNodeWithContentDescription("2 sin completar").performClick()
        state = Ongoing(Transfers(ready = 12))
        compose.onNodeWithContentDescription("Ver las 12 nuevas").performClick()
        assertEquals(listOf("downloads", "export", "downloads", "recent"), opened)
    }

    @Test
    fun theScreenThatAlreadyShowsItLeavesItOut() {
        state = Ongoing(Transfers(active = 1), ExportStatus.Copying(450, 1_000))
        showing = Showing.Downloads
        show()
        compose.onNodeWithTag(OngoingTags.TRANSFERS).assertDoesNotExist()
        compose.onNodeWithTag(OngoingTags.EXPORT).assertIsDisplayed()
        showing = Showing.Export
        compose.onNodeWithTag(OngoingTags.TRANSFERS).assertIsDisplayed()
        compose.onNodeWithTag(OngoingTags.EXPORT).assertDoesNotExist()
        showing = Showing.Downloads
        state = Ongoing(Transfers(ready = 1))
        compose.onNodeWithContentDescription("Ver la pista nueva").assertIsDisplayed()
    }

    @Test
    fun eachNotificationKeepsItsOwnPlace() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intents = Place.entries.map { RequestedPlace.open(context, it) }
        for ((place, intent) in Place.entries.zip(intents)) {
            val requested = RequestedPlace().apply { offer(shadowOf(intent).savedIntent) }
            assertEquals(place, requested.pending.value)
        }
        assertNull(RequestedPlace().apply { offer(Intent().putExtra("com.beatvault.app.PLACE", "Nowhere")) }.pending.value)
    }
}
