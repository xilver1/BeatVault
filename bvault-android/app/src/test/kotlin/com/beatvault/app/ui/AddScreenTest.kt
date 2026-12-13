package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.download
import com.beatvault.app.ui.add.AddActions
import com.beatvault.app.ui.add.AddScreen
import com.beatvault.app.ui.add.AddTags
import com.beatvault.app.ui.add.AddUiState
import com.beatvault.app.ui.add.SearchState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.upload.FileUpload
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

    private fun scrollTo(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun aFailureExplainsItselfAndCanBeRetried() {
        val failed = download(a, DownloadStage.Failed, "Warm up").copy(error = "ERROR: Sign in to confirm you\u2019re not a bot")
        var retried = false
        var connecting = false
        show(
            AddUiState(downloads = listOf(failed)),
            actions = AddActions(onRetry = { retried = it == failed }, onOpenYouTubeAccount = { connecting = true }),
        )
        scrollTo("Reintentar")
        shows("Fallida")
        shows("YouTube desconfía de la descarga")
        compose.onNodeWithText("Ver mi cuenta de YouTube").performClick()
        assertTrue(connecting)
        shows("Warm up")
        compose.onNodeWithText("Reintentar").performClick()
        assertTrue(retried)
    }

    @Test
    fun theSelectionGoesToTheChosenPlaylist() {
        val techno = Playlist("p1", "Techno", 3)
        val chosen = mutableListOf<Playlist?>()
        show(
            AddUiState(results, selection = setOf(a), playlists = listOf(techno), youTubeOpen = true),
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
        show(AddUiState(results, downloadedBefore = setOf(a), youTubeOpen = true))
        compose.onNodeWithTag(AddTags.DOWNLOAD).assertDoesNotExist()
        compose.onNodeWithText("Solar Drift").assertIsNotEnabled()
        shows("Ya la tienes")
    }

    @Test
    fun theKeyboardStartsTheSearch() {
        var searches = 0
        show(AddUiState(youTubeOpen = true), query = "solar", actions = AddActions(onSearch = { searches++ }))
        shows("Tus playlists de YouTube")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(1, searches)
    }

    @Test
    fun choosingAResultPutsTheKeyboardAway() {
        show(AddUiState(results, youTubeOpen = true), query = "solar")
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithText("Solar Drift").performClick()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun neverShowsAnEmptyListWhenItCouldNotBeRead() {
        show(AddUiState(downloads = null, downloadsError = AppError.Network))
        scrollTo("No se puede conectar")
        shows("No se puede conectar")
    }

    @Test
    fun everySourceIsOffered() {
        val opened = mutableListOf<String>()
        show(
            AddUiState(downloads = emptyList()),
            actions = AddActions(
                onYouTube = { opened += "youtube" },
                onSoulseek = { opened += "soulseek" },
                onDrive = { opened += "drive" },
                onPhone = { opened += "phone" },
            ),
        )
        for (source in listOf("YouTube", "Soulseek", "Google Drive", "Este móvil")) compose.onNodeWithText(source).performClick()
        assertEquals(listOf("youtube", "soulseek", "drive", "phone"), opened)
        scrollTo("Aquí verás cómo van")
    }

    @Test
    fun uploadsSayHowTheyEnded() {
        val uploads = listOf(
            FileUpload(1, "Solar Drift.mp3", FileUpload.State.Uploading),
            FileUpload(2, "Low Tide.ogg", FileUpload.State.Failed(FileUpload.Problem.Unsupported)),
        )
        show(AddUiState(downloads = emptyList(), uploads = uploads))
        scrollTo("Deja la app abierta")
        scrollTo("Solar Drift.mp3")
        shows("Subiendo")
        scrollTo("Ese formato no se puede usar")
    }

    @Test
    fun aYouTubePlaylistKeepsItsName() {
        var created = ""
        var all = 0
        show(
            AddUiState(results.copy(playlist = "Verano"), selection = setOf(a), downloadedBefore = setOf(b), youTubeOpen = true),
            actions = AddActions(onDownloadToNew = { created = it }, onToggleAll = { all++ }),
        )
        shows("2 vídeos · 1 ya lo tienes")
        compose.onNodeWithText("Quitar todos").performClick()
        assertEquals(1, all)
        compose.onNodeWithTag(AddTags.DOWNLOAD).performClick()
        compose.onNodeWithText("Nueva playlist").performClick()
        compose.onNodeWithText("Crear").performClick()
        assertEquals("Verano", created)
    }

    @Test
    fun aPrivatePlaylistLeadsToTheAccount() {
        var opened = false
        show(AddUiState(SearchState.Failed(AppError.YouTubeSignIn), youTubeOpen = true), actions = AddActions(onOpenYouTubeAccount = { opened = true }))
        shows("No se puede ver esa playlist")
        compose.onNodeWithText("Ver mi cuenta de YouTube").performClick()
        assertTrue(opened)
    }
}
