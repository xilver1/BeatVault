package com.beatvault.app.ui

import com.beatvault.app.FakeLibraryRepository
import com.beatvault.app.FakeFileExport
import com.beatvault.app.FakeMusicPlayer
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.LibraryFocus
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.track
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.library.LibraryViewModel
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val library = FakeLibraryRepository(
        track("a", "Alpha"),
        track("b", "Beta"),
        track("c", "Gamma", bpm = null, status = AnalysisStatus.Failed),
    )
    private val playlists = FakePlaylistRepository()
    private val player = FakeMusicPlayer()
    private val files = FakeFileExport()

    private val focus = LibraryFocus()

    @Test
    fun theSelectedFilesAreSavedAlsoThoseOutOfTheSearch() = runTest {
        val vm = viewModel()
        vm.onToggle("a")
        vm.onToggle("c")
        vm.onQueryChange("Alpha")
        runCurrent()
        vm.onSaveSelection("content://tree/Descargas")
        runCurrent()
        val (folder, subfolder, hashes) = files.saved.single()
        assertEquals("Descargas", folder.name)
        assertNull("library tracks go straight in", subfolder)
        assertEquals(listOf("a", "c"), hashes)
        assertTrue(vm.state.value.selection.isEmpty())
        assertEquals(UiMessage.FilesSaving(2, "Descargas"), vm.message.value)
    }

    @Test
    fun whatWasJustDownloadedCanBeSeen() = runTest {
        val vm = viewModel()
        vm.onQueryChange("other")
        focus.on(LibraryFocus.Target.Recent)
        runCurrent()
        assertEquals(TrackFilter(onlyRecent = true), vm.filter.value)
        vm.onOnlyUnanalyzedChange(true)
        focus.on(LibraryFocus.Target.OneTrack("b"))
        runCurrent()
        assertEquals("no filter may leave it out", TrackFilter(), vm.filter.value)
        assertEquals("b", vm.state.value.highlighted)
        assertNull("only once", focus.pending.value)
        vm.onQueryChange("x")
        runCurrent()
        assertNull(vm.state.value.highlighted)
    }

    private fun TestScope.viewModel() = LibraryViewModel(library, playlists, player, focus, files).also {
        backgroundScope.launch { it.state.collect {} }
        advanceUntilIdle()
    }

    private val LibraryViewModel.hashes get() = state.value.tracks?.map { it.hash }

    @Test
    fun showsTheCacheWhileRefreshing() = runTest(main.dispatcher) {
        library.gate = CompletableDeferred()
        val vm = viewModel()
        vm.onVisible()
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), vm.hashes)
        assertTrue(vm.state.value.sync.running)
        assertFalse("a background refresh shows no indicator", vm.state.value.sync.requestedByUser)

        vm.onRefresh() // pulled meanwhile: shown, but not started twice
        advanceUntilIdle()
        assertTrue(vm.state.value.sync.requestedByUser)
        library.gate!!.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.state.value.sync.running)
        assertEquals(1, library.refreshes)
    }

    @Test
    fun aFailedRefreshKeepsTheTracksAndClearsOnRecovery() = runTest(main.dispatcher) {
        val vm = viewModel()
        library.refreshResult = Outcome.Failure(AppError.Network)
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(AppError.Network, vm.state.value.sync.error)
        assertEquals(3, vm.hashes?.size)

        library.refreshResult = Outcome.Success(Unit)
        vm.onRefresh()
        advanceUntilIdle()
        assertNull(vm.state.value.sync.error)
    }

    @Test
    fun refreshesThePlaylistsItOffersToAddTo() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(1, playlists.listRefreshes)

        playlists.failure = Outcome.Failure(AppError.Network)
        vm.onRefresh()
        advanceUntilIdle()
        assertEquals(AppError.Network, vm.state.value.sync.error)
        assertEquals("the tracks are refreshed regardless", 2, library.refreshes)
    }

    @Test
    fun searchAndFilter() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onQueryChange("bet")
        assertEquals("the field must not wait for the query", "bet", vm.filter.value.query)
        advanceUntilIdle()
        assertEquals(listOf("b"), vm.hashes)

        vm.onQueryChange("")
        vm.onOnlyUnanalyzedChange(true)
        advanceUntilIdle()
        assertEquals(listOf("c"), vm.hashes)
    }

    @Test
    fun playsTheListAsItIsOnScreen() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onPlay("b")
        assertEquals(listOf(listOf("a", "b", "c") to "b"), player.played)
        advanceUntilIdle()
        assertEquals("b", vm.state.value.playing)

        vm.onQueryChange("gamma")
        advanceUntilIdle()
        vm.onPlay("c")
        assertEquals(listOf("c") to "c", player.played.last())
        vm.onPlay("gone")
        assertEquals(2, player.played.size)
    }

    @Test
    fun aSelectionBuiltOverTwoSearchesGoesToThePlaylist() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onToggle("a")
        vm.onToggle("c")
        vm.onToggle("c")
        vm.onQueryChange("beta")
        vm.onToggle("b")
        vm.onAddSelectionTo("Techno")
        advanceUntilIdle()

        assertEquals(listOf("Techno" to setOf("a", "b")), playlists.added)
        assertTrue(vm.state.value.selection.isEmpty())
        assertEquals(UiMessage.AddedToPlaylist(2, "Techno"), vm.message.value)
    }

    @Test
    fun theSelectionSurvivesAFailedAdd() = runTest(main.dispatcher) {
        val vm = viewModel()
        playlists.failure = Outcome.Failure(AppError.Network)
        vm.onToggle("a")
        vm.onAddSelectionTo("Techno")
        advanceUntilIdle()
        assertEquals(setOf("a"), vm.state.value.selection)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }
}
