package com.beatvault.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.ui.soulseek.SoulseekActions
import com.beatvault.app.ui.soulseek.SoulseekScreen
import com.beatvault.app.ui.soulseek.SoulseekTags
import com.beatvault.app.ui.soulseek.SoulseekUiState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.soulseek.Confidence
import com.beatvault.core.soulseek.FoundTrack
import com.beatvault.core.soulseek.SearchMode
import com.beatvault.core.soulseek.SearchProblem
import com.beatvault.core.soulseek.SearchStep
import com.beatvault.core.soulseek.SoulseekSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestones M15 and M16: what each state of the Soulseek screen shows and offers (Robolectric). */
@RunWith(AndroidJUnit4::class)
class SoulseekScreenTest {
    @get:Rule val compose = createComposeRule()

    private val search = SoulseekSearch(1, "Un tema de Colombo", SearchMode.Described, running = false)

    private fun show(state: SoulseekUiState, prompt: String = "", actions: SoulseekActions = SoulseekActions()) =
        compose.setContent { BvTheme { SoulseekScreen(state, prompt, actions) } }

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun thereIsNothingToSearchForUntilItIsWritten() {
        var example = ""
        show(SoulseekUiState(), actions = SoulseekActions(onPromptChange = { example = it }))
        compose.onNodeWithTag(SoulseekTags.SEARCH).assertIsNotEnabled()
        compose.onNodeWithText("Colombo", substring = true).performClick()
        assertTrue(example, "Yellowstone" in example)
    }

    @Test
    fun theWaitShowsWhatIsBeingSearched() {
        val steps = listOf(SearchStep("colombo yellowstone", 12), SearchStep("colombo remix", null))
        show(SoulseekUiState(search = search.copy(running = true, steps = steps)))
        shows("Un tema de Colombo")
        shows("colombo yellowstone")
        shows("12 archivos")
        shows("Puedes salir")
    }

    @Test
    fun candidatesSayHowGoodTheyAre() {
        val toggled = mutableListOf<Int>()
        val chosen = mutableListOf<Playlist?>()
        val tracks = listOf(
            FoundTrack(1, "Vertigo", "Colombo", "Yellowstone Remix", null, Confidence.High, true, "mp3", 320, 372.0, 5, 4),
            FoundTrack(2, "Vertigo", "Colombo", null, "Es el original", Confidence.Low, false, "mp3", 192, 348.0, 5, 1, false),
            FoundTrack(3, "Night Rider", format = "wav", sizeBytes = 5, download = DownloadStage.Downloading),
        )
        show(
            SoulseekUiState(search = search.copy(reply = "Es «Vertigo».", tracks = tracks), selection = setOf(1)),
            actions = SoulseekActions(onToggle = { toggled += it }, onDownload = { chosen += it }),
        )
        shows("Es «Vertigo».")
        shows("MP3 320 · 6:12 · 4 usuarios")
        shows("Muy probable")
        shows("Es el original")
        shows("Otra calidad o formato")
        shows("Hay que hacer cola")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Night Rider"))
        compose.onNodeWithText("Night Rider").assertIsNotEnabled()
        compose.onNodeWithText("Es el original").performClick()
        assertEquals(listOf(2), toggled)
        compose.onNodeWithTag(SoulseekTags.DOWNLOAD).performClick()
        compose.onNodeWithText("Solo a la biblioteca").performClick()
        assertEquals(listOf<Playlist?>(null), chosen)
    }

    @Test
    fun findingNothingIsExplained() {
        show(SoulseekUiState(search = search))
        shows("No hay candidatos")
    }

    @Test
    fun withoutTheModelThereIsStillAWay() {
        var words = false
        show(SoulseekUiState(search = search.copy(problem = SearchProblem.BudgetSpent)), actions = SoulseekActions(onUseWords = { words = true }))
        shows("Se ha gastado el presupuesto")
        compose.onNodeWithText("Buscar por palabras").performClick()
        assertTrue(words)
    }

    @Test
    fun aServerWithoutAnAccountSaysSo() {
        show(SoulseekUiState(error = AppError.NotSetUp))
        shows("Tu servidor aún no tiene Soulseek")
    }
}
