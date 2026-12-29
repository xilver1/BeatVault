package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.ui.add.AddActions
import com.beatvault.app.ui.add.AddScreen
import com.beatvault.app.ui.add.AddTags
import com.beatvault.app.ui.add.AddUiState
import com.beatvault.app.ui.soundcloud.Listing
import com.beatvault.app.ui.soundcloud.SoundCloudAccount
import com.beatvault.app.ui.soundcloud.SoundCloudActions
import com.beatvault.app.ui.soundcloud.SoundCloudScreen
import com.beatvault.app.ui.soundcloud.SoundCloudTags
import com.beatvault.app.ui.soundcloud.SoundCloudUiState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.soundcloud.SoundCloudQuality
import com.beatvault.core.soundcloud.SoundCloudTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestone M25: what the SoundCloud screen marks and lets choose (Robolectric). */
@RunWith(AndroidJUnit4::class)
class SoundCloudScreenTest {
    @get:Rule val compose = createComposeRule()

    private val tracks = listOf(
        SoundCloudTrack("https://soundcloud.com/a/1", "Solar Drift", "Label", 372.0, quality = SoundCloudQuality.Original),
        SoundCloudTrack("https://soundcloud.com/a/2", "Night Bus", externalDownload = "https://example.com/free"),
        SoundCloudTrack("https://soundcloud.com/a/3", "Signed Single", quality = SoundCloudQuality.Drm),
        SoundCloudTrack("https://soundcloud.com/a/4", "Go Plus", quality = SoundCloudQuality.Preview),
    )

    @Test
    fun theAddTabHasACardForIt() {
        var opened = false
        compose.setContent { BvTheme { AddScreen(AddUiState(), "", AddActions(onSoundCloud = { opened = true })) } }
        compose.onNodeWithTag(AddTags.SOUNDCLOUD).performClick()
        assertTrue(opened)
    }

    @Test
    fun eachTrackSaysWhatItWouldGiveAndOnlyThoseThatGiveSomethingCanBeChosen() {
        val toggled = mutableListOf<String>()
        compose.setContent {
            BvTheme {
                SoundCloudScreen(
                    SoundCloudUiState(account = SoundCloudAccount.Ready, likes = Listing(tracks)),
                    "",
                    SoundCloudActions(onToggle = { toggled += it.title }),
                )
            }
        }
        compose.onNodeWithText("2 se pueden descargar · 1 original").assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        // Each row's title, what it would give and whether it can be chosen.
        for ((title, mark, choosable) in listOf(
            Triple("Solar Drift", "Original", true),
            Triple("Night Bus", "AAC 160", true),
            Triple("Signed Single", "Con DRM", false),
            Triple("Go Plus", "Solo 30 s", false),
        )) {
            list.performScrollToNode(hasText(title, substring = true))
            val row = compose.onNode(hasText(title, substring = true) and hasText(mark, substring = true))
            if (choosable) row.assertIsEnabled() else row.assertIsNotEnabled()
        }
        compose.onNodeWithText("Descarga de su autor").assertExists()
        list.performScrollToNode(hasText("Solar Drift", substring = true))
        compose.onNodeWithText("Solar Drift", substring = true).performClick()
        assertEquals(listOf("Solar Drift"), toggled)
    }

    @Test
    fun theChoiceIsDownloaded() {
        compose.setContent {
            BvTheme {
                SoundCloudScreen(SoundCloudUiState(account = SoundCloudAccount.Ready, likes = Listing(tracks), selection = setOf(tracks[0].url)), "", SoundCloudActions())
            }
        }
        compose.onNodeWithTag(SoundCloudTags.DOWNLOAD).assertIsDisplayed()
    }
}
