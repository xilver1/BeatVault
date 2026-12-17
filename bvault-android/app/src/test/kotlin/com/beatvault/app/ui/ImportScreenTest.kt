package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.FakeSpotifyImports
import com.beatvault.app.download
import com.beatvault.app.importTrack
import com.beatvault.app.ui.downloads.DownloadsActions
import com.beatvault.app.ui.downloads.DownloadsScreen
import com.beatvault.app.ui.downloads.DownloadsTab
import com.beatvault.app.ui.downloads.DownloadsUiState
import com.beatvault.app.ui.downloads.WaitingTags
import com.beatvault.app.ui.imports.ImportActions
import com.beatvault.app.ui.imports.ImportScreen
import com.beatvault.app.ui.imports.ImportTags
import com.beatvault.app.ui.imports.ImportUiState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.Lane
import com.beatvault.core.imports.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** Milestone M18 on screen: the two options of each track, the plan, and what waits (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1400dp")
class ImportScreenTest {
    @get:Rule val compose = createComposeRule()

    private val import = FakeSpotifyImports().import.copy(
        youTube = Progress(2, 1, 3),
        soulseek = Progress(1, 1, 3),
        tracks = listOf(importTrack(0), importTrack(1, soulseek = Lane.NotFound), importTrack(2, Lane.Searching, Lane.Searching)),
    )

    @Test
    fun theSuggestedOptionIsMarkedAndAnotherCanBeChosen() {
        var chosen: Choice? = null
        var reviewing = false
        compose.setContent {
            BvTheme { ImportScreen(ImportUiState(import = import), ImportActions(onChoose = { chosen = it }, onReview = { reviewing = true })) }
        }
        compose.onNodeWithText("2 / 3 · 1 comprobados").assertIsDisplayed()
        compose.onAllNodesWithTag(ImportTags.SOULSEEK)[0].assertIsSelected()
        compose.onAllNodesWithTag(ImportTags.YOUTUBE)[1].assertIsSelected()
        compose.onNodeWithText("1 de Soulseek · 1 de YouTube").assertIsDisplayed()
        compose.onNodeWithText("1 buscándose", substring = true).assertIsDisplayed()

        compose.onAllNodesWithTag(ImportTags.YOUTUBE)[0].performClick()
        assertEquals(Choice.YouTube(0, "video0xxxxx"), chosen)
        compose.onNodeWithTag(ImportTags.REVIEW).performClick()
        assertTrue(reviewing)
    }

    @Test
    fun thePlanIsConfirmedWithItsPlaylistName() {
        var confirmed = false
        val state = ImportUiState(import = import, reviewing = true, playlistName = "Perreo")
        compose.setContent { BvTheme { ImportScreen(state, ImportActions(onConfirm = { confirmed = true })) } }
        compose.onNodeWithText("De Soulseek").assertIsDisplayed()
        compose.onNodeWithText("Buscando todavía").assertIsDisplayed()
        compose.onNodeWithTag(ImportTags.CONFIRM).performClick()
        assertTrue(confirmed)
    }

    @Test
    fun whatWaitsCanComeFromYouTubeOrBeCancelled() {
        val waiting = download("w", DownloadStage.Waiting).copy(
            source = DownloadSource.Soulseek,
            attempts = 2,
            waitingUntil = Instant.now().plusSeconds(600),
            date = Instant.now(),
            chosenIn = Download.ImportRef("i1", 0),
        )
        var fromYouTube: Download? = null
        var cancelled: Download? = null
        compose.setContent {
            BvTheme {
                DownloadsScreen(
                    DownloadsUiState(listOf(waiting), tab = DownloadsTab.Waiting),
                    DownloadsActions(onFromYouTube = { fromYouTube = it }, onCancel = { cancelled = it }),
                )
            }
        }
        compose.onNodeWithText("En espera (1)").assertIsDisplayed()
        compose.onNodeWithText("Intentado 2 veces", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(WaitingTags.FROM_YOUTUBE).performClick()
        compose.onNodeWithTag(WaitingTags.CANCEL).performClick()
        assertEquals(waiting, fromYouTube)
        assertEquals(waiting, cancelled)
    }
}
