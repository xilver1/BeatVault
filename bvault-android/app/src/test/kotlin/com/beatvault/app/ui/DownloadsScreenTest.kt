package com.beatvault.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.download
import com.beatvault.app.track
import com.beatvault.app.ui.components.BvBottomBar
import com.beatvault.app.ui.components.BvTab
import com.beatvault.app.ui.downloads.DownloadGroup
import com.beatvault.app.ui.downloads.DownloadOrder
import com.beatvault.app.ui.downloads.DownloadsActions
import com.beatvault.app.ui.downloads.DownloadsScreen
import com.beatvault.app.ui.downloads.DownloadsTags
import com.beatvault.app.ui.downloads.DownloadsUiState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.network.AppError
import com.beatvault.core.upload.FileUpload
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What each state of the Downloads tab shows and offers (Robolectric). */
@RunWith(AndroidJUnit4::class)
class DownloadsScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(state: DownloadsUiState, actions: DownloadsActions = DownloadsActions()) =
        compose.setContent { BvTheme { DownloadsScreen(state, actions) } }

    private fun scrollTo(text: String) =
        compose.onNodeWithTag(DownloadsTags.LIST).performScrollToNode(hasText(text, substring = true))

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun aFailureExplainsItselfAndCanBeRetried() {
        val failed = download("a", DownloadStage.Failed, "Warm up").copy(error = "ERROR: Sign in to confirm you\u2019re not a bot")
        var retried = false
        var connecting = false
        show(
            DownloadsUiState(listOf(failed)),
            DownloadsActions(onRetry = { retried = it == failed }, onOpenYouTubeAccount = { connecting = true }),
        )
        shows("Fallida")
        shows("YouTube desconfía de la descarga")
        shows("Warm up")
        compose.onNodeWithText("Ver mi cuenta de YouTube").performClick()
        assertTrue(connecting)
        compose.onNodeWithText("Reintentar").performClick()
        assertTrue(retried)
    }

    @Test
    fun aSpotifyTrackYouTubeHasNotIsLookedForOnSoulseek() {
        val failed = download("a", DownloadStage.Failed)
            .copy(videoId = "spotify:" + "a".repeat(22), title = "Dúo - Besos", error = "Not on YouTube: no candidate is the recording Spotify has")
        var asked: String? = null
        show(DownloadsUiState(listOf(failed)), DownloadsActions(onSearchSoulseek = { asked = it }))
        shows("no está la misma grabación que en Spotify")
        compose.onNodeWithText("Reintentar").assertDoesNotExist()
        compose.onNodeWithText("Buscar en Soulseek").performClick()
        assertEquals("Dúo - Besos", asked)
    }

    @Test
    fun theOrderCanBeChanged() {
        val orders = mutableListOf<DownloadOrder>()
        show(DownloadsUiState(listOf(download("a", DownloadStage.Ready).copy(date = Instant.now()))), DownloadsActions(onOrderChange = { orders += it }))
        shows("Hoy")
        for (label in listOf("Fuente", "Peso", "Estado")) {
            compose.onNodeWithText("Día").performClick()
            compose.onNodeWithText(label).performClick()
        }
        assertEquals(listOf(DownloadOrder.Source, DownloadOrder.Size, DownloadOrder.Stage), orders)
    }

    @Test
    fun byStageEachGroupSaysWhatItIs() {
        show(DownloadsUiState(DownloadStage.entries.map { download(it.name, it) }, order = DownloadOrder.Stage))
        for (title in listOf("En marcha", "Sin completar", "Completadas, sin analizar", "Completadas y analizadas")) scrollTo(title)
    }

    @Test
    fun neverSaysThereAreNoneWhenTheyCouldNotBeRead() {
        show(DownloadsUiState(downloads = null, error = AppError.Network))
        shows("No se puede conectar")
        compose.onNodeWithText("Aún no hay descargas").assertDoesNotExist()
    }

    @Test
    fun withoutAnyItLeadsToAdding() {
        var adding = false
        show(DownloadsUiState(emptyList()), DownloadsActions(onAdd = { adding = true }))
        shows("Aún no hay descargas")
        compose.onNodeWithText("Añadir").performClick()
        assertTrue(adding)
    }

    @Test
    fun uploadsSayHowTheyEnded() {
        val uploads = listOf(
            FileUpload(1, "Solar Drift.mp3", FileUpload.State.Uploading),
            FileUpload(2, "Low Tide.ogg", FileUpload.State.Failed(FileUpload.Problem.Unsupported)),
        )
        show(DownloadsUiState(emptyList(), uploads = uploads))
        shows("Deja la app abierta")
        shows("Solar Drift.mp3")
        shows("Subiendo")
        scrollTo("Ese formato no se puede usar")
    }

    @Test
    fun theyHaveTheirOwnTab() {
        val chosen = mutableListOf<BvTab>()
        compose.setContent { BvTheme { BvBottomBar(BvTab.Library) { chosen += it } } }
        for (tab in listOf("Playlists", "Añadir", "Descargas")) compose.onNodeWithText(tab).performClick()
        assertEquals(listOf(BvTab.Playlists, BvTab.Add, BvTab.Downloads), chosen)
    }

    private fun named(id: String, stage: DownloadStage, title: String) = download(id, stage).copy(title = title)

    @Test
    fun bySourceTheyStartClosedAndSayWhatIsInside() {
        val opened = mutableListOf<Pair<DownloadGroup, Boolean>>()
        var state by mutableStateOf(
            DownloadsUiState(
                listOf(
                    named("a", DownloadStage.Ready, "Solar Drift"),
                    named("b", DownloadStage.Downloading, "Warm up").copy(source = DownloadSource.Soulseek),
                ),
                order = DownloadOrder.Source,
            ),
        )
        compose.setContent {
            BvTheme { DownloadsScreen(state, DownloadsActions(onOpenGroup = { group, open -> opened += group to open })) }
        }
        shows("YouTube")
        shows("Soulseek")
        shows("1 en marcha")
        compose.onNodeWithText("Solar Drift").assertDoesNotExist()
        compose.onNodeWithText("YouTube").performClick()
        val youTube = DownloadGroup.From(DownloadSource.YouTube)
        assertEquals(listOf<Pair<DownloadGroup, Boolean>>(youTube to true), opened)
        state = state.copy(chosen = mapOf((DownloadOrder.Source to youTube) to true))
        shows("Solar Drift")
        compose.onNodeWithText("Warm up").assertDoesNotExist()
        state = state.copy(order = DownloadOrder.Day)
        shows("Warm up")
    }

    @Test
    fun closingAGroupFromTheMiddleLeavesItsHeadingInSight() {
        var state by mutableStateOf(
            DownloadsUiState(
                (1..60).map { named("y$it", DownloadStage.Ready, "Y$it").copy(jobId = it.toLong()) } +
                    (61..120).map { named("s$it", DownloadStage.Ready, "S$it").copy(jobId = it.toLong(), source = DownloadSource.Soulseek) },
                order = DownloadOrder.Source,
                chosen = DownloadSource.entries.associate { (DownloadOrder.Source to DownloadGroup.From(it) as DownloadGroup) to true },
            ),
        )
        compose.setContent {
            BvTheme {
                DownloadsScreen(state, DownloadsActions(onOpenGroup = { group, open ->
                    state = state.copy(chosen = state.chosen + ((state.order to group) to open))
                }))
            }
        }
        scrollTo("Y50")
        compose.onNode(hasText("YouTube") and hasStateDescription("Desplegado")).performClick()
        compose.onNode(hasText("YouTube") and hasStateDescription("Plegado")).assertIsDisplayed()
        compose.onNode(hasText("Soulseek") and hasStateDescription("Desplegado")).assertIsDisplayed()
    }

    @Test
    fun oneInTheLibraryLeadsToIt() {
        val seen = mutableListOf<String>()
        show(
            DownloadsUiState(listOf(named("a", DownloadStage.Ready, "Solar Drift").copy(track = track("h1")), named("b", DownloadStage.Queued, "Warm up"))),
            DownloadsActions(onOpenTrack = { seen += it }),
        )
        compose.onNodeWithText("Solar Drift").performClick()
        compose.onNodeWithText("Warm up").assertHasNoClickAction()
        assertEquals(listOf("h1"), seen)
    }
}
