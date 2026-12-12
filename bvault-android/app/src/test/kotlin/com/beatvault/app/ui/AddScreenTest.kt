package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.download
import com.beatvault.app.ui.add.AddActions
import com.beatvault.app.ui.add.AddScreen
import com.beatvault.app.ui.add.AddTags
import com.beatvault.app.ui.add.AddUiState
import com.beatvault.app.ui.add.SearchState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.youtube.DownloadStage
import com.beatvault.core.youtube.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestone M12a: what each state of the Add screen shows and offers (Robolectric). */
@RunWith(AndroidJUnit4::class)
class AddScreenTest {
    @get:Rule val compose = createComposeRule()

    private val a = "aaaaaaaaaaa"
    private val b = "bbbbbbbbbbb"
    private val results = SearchState.Found(listOf(Video(a, "Solar Drift", "Label", 372.0), Video(b, "Low Tide")))

    private fun show(state: AddUiState, query: String = "", actions: AddActions = AddActions()) =
        compose.setContent { BvTheme { AddScreen(state, query, actions) } }

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun aFailureExplainsItselfAndCanBeRetried() {
        val failed = download(a, DownloadStage.Failed, "Warm up").copy(error = "ERROR: Sign in to confirm you\u2019re not a bot")
        var retried = false
        show(AddUiState(downloads = listOf(failed)), actions = AddActions(onRetry = { retried = it == failed }))
        shows("Fallida")
        shows("Sincroniza de nuevo tus cookies")
        shows("Warm up")
        compose.onNodeWithText("Reintentar").performClick()
        assertTrue(retried)
    }

    @Test
    fun theSelectionGoesToTheChosenPlaylist() {
        val techno = Playlist("p1", "Techno", 3)
        val chosen = mutableListOf<Playlist?>()
        show(
            AddUiState(results, selection = setOf(a), playlists = listOf(techno)),
            actions = AddActions(onDownload = { chosen += it }),
        )
        shows("6:12 · Label")
        compose.onNodeWithContentDescription("Descargar 1").assertIsDisplayed() // what TalkBack reads
        compose.onNodeWithTag(AddTags.DOWNLOAD).performClick()
        compose.onNodeWithText("Techno").performClick()
        compose.onNodeWithTag(AddTags.DOWNLOAD).performClick()
        compose.onNodeWithText("Solo a la biblioteca").performClick()
        assertEquals(listOf(techno, null), chosen)
    }

    @Test
    fun noButtonWithoutASelectionAndOwnedVideosAreDisabled() {
        show(AddUiState(results, downloadedBefore = setOf(a)))
        compose.onNodeWithTag(AddTags.DOWNLOAD).assertDoesNotExist()
        compose.onNodeWithText("Solar Drift").assertIsNotEnabled()
        shows("Ya la tienes")
    }

    @Test
    fun theKeyboardStartsTheSearch() {
        var searches = 0
        show(AddUiState(downloads = emptyList()), query = "solar", actions = AddActions(onSearch = { searches++ }))
        shows("Añade música desde YouTube")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(1, searches)
    }

    @Test
    fun choosingAResultPutsTheKeyboardAway() {
        show(AddUiState(results), query = "solar")
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithText("Solar Drift").performClick()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun neverShowsAnEmptyListWhenItCouldNotBeRead() {
        show(AddUiState(downloads = null, downloadsError = AppError.Network))
        shows("No se ha podido cargar")
    }

    @Test
    fun aPlaylistLinkIsExplained() {
        show(AddUiState(SearchState.PlaylistLink), query = "https://www.youtube.com/playlist?list=PL1")
        shows("Ese enlace es una playlist")
    }
}
