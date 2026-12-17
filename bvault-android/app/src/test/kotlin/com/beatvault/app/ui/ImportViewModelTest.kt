package com.beatvault.app.ui

import androidx.lifecycle.SavedStateHandle
import com.beatvault.app.FakeDownloads
import com.beatvault.app.FakeSpotifyImports
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.importTrack
import com.beatvault.app.monitor
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.imports.ImportFilter
import com.beatvault.app.ui.imports.ImportViewModel
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.ImportSummary
import com.beatvault.core.imports.Lane
import com.beatvault.core.network.AppError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Milestone M18: the suggested sources, what the user changes, and the plan they confirm. */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val imports = FakeSpotifyImports()
    private val link = "https://open.spotify.com/playlist/37i9dQZF1DX6J5NfMJS675"

    private fun TestScope.viewModel(vararg args: Pair<String, Any>) =
        ImportViewModel(imports, monitor(FakeDownloads()), SavedStateHandle(mapOf(*args))).also { vm ->
            backgroundScope.launch { vm.follow() }
            runCurrent()
        }

    @Test
    fun theSuggestedSourcesMakeThePlanAndTheUserHasTheLastWord() = runTest(main.dispatcher) {
        imports.import = imports.import.copy(
            tracks = listOf(
                importTrack(0),
                importTrack(1, soulseek = Lane.Weak),
                importTrack(2, youTube = Lane.NotFound, soulseek = Lane.NotFound),
                importTrack(3, youTube = Lane.Searching, soulseek = Lane.Searching),
                importTrack(4, owned = true),
            ),
        )
        val vm = viewModel("url" to link)
        assertEquals("the link is imported once", listOf(link), imports.started)
        val state = vm.state.value
        assertEquals(
            "a track still searched for waits for the next confirmation",
            listOf(Choice.Soulseek(0, 0), Choice.YouTube(1, "video1xxxxx")),
            state.plan,
        )
        assertEquals(1, state.toDecide)
        assertEquals(1, state.stillSearching)
        assertEquals(1, state.owned)

        vm.onChoose(Choice.YouTube(0, "video0xxxxx"))
        vm.onSkip(1)
        vm.onFilterChange(ImportFilter.ToDecide)
        assertEquals(listOf(1, 2), vm.state.value.shown.map { it.position })

        vm.onReview()
        assertEquals("Perreo", vm.state.value.playlistName)
        vm.onPlaylistNameChange("Perreo 2000")
        vm.onConfirm()
        runCurrent()
        assertEquals(listOf(Triple("i1", "Perreo 2000", listOf<Choice>(Choice.YouTube(0, "video0xxxxx")))), imports.plans)
        assertTrue(vm.message.value is UiMessage.DownloadsStarted)
        assertEquals(false, vm.state.value.reviewing)
    }

    @Test
    fun withoutALinkOneIsPastedOrARecentOneOpened() = runTest(main.dispatcher) {
        imports.recent = listOf(ImportSummary("i0", "Antes", 12, java.time.Instant.EPOCH))
        val vm = viewModel()
        assertTrue(vm.state.value.choosing)
        assertEquals(listOf("i0"), vm.state.value.recent?.map { it.id })

        vm.onLinkChange("una canción cualquiera")
        vm.onStartLink()
        assertTrue(vm.state.value.linkInvalid)
        vm.onLinkChange("Mira https://open.spotify.com/playlist/37i9dQZF1DX6J5NfMJS675?si=x")
        vm.onStartLink()
        runCurrent()
        assertEquals(listOf(link), imports.started)
        assertEquals("i1", vm.state.value.import?.id)
    }

    @Test
    fun aRecentImportOpensWithoutStartingAnother() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onOpenRecent("i1")
        runCurrent()
        assertTrue(imports.started.isEmpty())
        assertEquals("i1", vm.state.value.import?.id)
    }

    @Test
    fun itKeepsLookingWhileSomethingIsSearchedFor() = runTest(main.dispatcher) {
        imports.import = imports.import.copy(tracks = listOf(importTrack(0, youTube = Lane.Searching)))
        val vm = viewModel("id" to "i1")
        assertTrue("an import that exists is not started again", imports.started.isEmpty())
        imports.import = imports.import.copy(tracks = listOf(importTrack(0)))
        advanceTimeBy(ImportViewModel.SEARCHING_EVERY.inWholeMilliseconds + 1)
        assertEquals(listOf(Choice.Soulseek(0, 0)), vm.state.value.plan)
    }

    @Test
    fun aLinkThatCantBeReadSaysWhy() = runTest(main.dispatcher) {
        imports.failure = FakeSpotifyImports.offline
        val vm = viewModel("url" to link)
        assertEquals(AppError.Network, vm.state.value.error)
        imports.failure = null
        vm.onRetry()
        runCurrent()
        assertEquals("i1", vm.state.value.import?.id)
    }
}
