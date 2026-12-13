package com.beatvault.app.ui

import androidx.lifecycle.SavedStateHandle
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.FakeSoulseek
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.monitor
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.soulseek.SoulseekViewModel
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.soulseek.FoundTrack
import com.beatvault.core.soulseek.SearchMode
import com.beatvault.core.soulseek.SearchStep
import com.beatvault.core.youtube.DownloadSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Milestones M15 and M16: asking, following and choosing. */
@OptIn(ExperimentalCoroutinesApi::class)
class SoulseekViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val soulseek = FakeSoulseek()
    private val playlists = FakePlaylistRepository()
    private val saved = SavedStateHandle()

    private fun TestScope.viewModel() = SoulseekViewModel(soulseek, playlists, monitor(), saved).also { vm ->
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.follow() }
        runCurrent()
    }

    private fun TestScope.search(vm: SoulseekViewModel, prompt: String) {
        vm.onPromptChange(prompt)
        vm.onSearch()
        runCurrent()
    }

    private fun track(id: Int, download: DownloadStage? = null) =
        FoundTrack(id, "Track $id", format = "mp3", sizeBytes = 1, download = download)

    private fun TestScope.finish(id: Long, vararg tracks: FoundTrack) {
        soulseek.searches[id] = soulseek.searches.getValue(id).copy(running = false, tracks = tracks.toList())
        advanceTimeBy(SoulseekViewModel.LOOK_EVERY)
        runCurrent()
    }

    @Test
    fun aSearchIsFollowedUntilItEnds() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, " algo de afro house ")
        assertEquals(listOf("algo de afro house" to SearchMode.Described), soulseek.started)
        assertTrue(vm.state.value.search!!.running)

        soulseek.searches[1] = soulseek.searches.getValue(1).copy(steps = listOf(SearchStep("afro house", null)))
        advanceTimeBy(SoulseekViewModel.LOOK_EVERY)
        runCurrent()
        assertEquals("afro house", vm.state.value.search!!.steps.single().query)

        finish(1, track(1))
        assertEquals(1, vm.state.value.search!!.tracks.size)
        val looks = soulseek.looks
        advanceTimeBy(SoulseekViewModel.LOOK_EVERY * 100)
        assertEquals("nothing left to follow", looks, soulseek.looks)
    }

    @Test
    fun theChosenOnesGoToThePlaylistAndAreFollowed() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "algo")
        finish(1, track(1), track(2), track(3, DownloadStage.Ready))
        vm.onToggle(1)
        vm.onToggle(2)
        vm.onToggle(2)
        vm.onToggle(3) // already here
        runCurrent()
        assertEquals(setOf(1), vm.state.value.selection)

        soulseek.searches[1] = soulseek.searches.getValue(1).copy(tracks = listOf(track(1, DownloadStage.Downloading), track(2)))
        vm.onDownload(Playlist("p1", "Techno", 0))
        runCurrent()
        assertEquals(listOf(setOf(1) to listOf("p1")), soulseek.downloaded)
        assertEquals(UiMessage.DownloadsStarted(DownloadSummary(1)), vm.message.value)
        assertTrue(vm.state.value.selection.isEmpty())

        soulseek.searches[1] = soulseek.searches.getValue(1).copy(tracks = listOf(track(1, DownloadStage.Ready), track(2)))
        advanceTimeBy(SoulseekViewModel.DOWNLOADS_EVERY)
        runCurrent()
        assertEquals(DownloadStage.Ready, vm.state.value.search!!.tracks[0].download)
    }

    @Test
    fun whatCouldNotBeAskedForStaysSelected() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "algo")
        finish(1, track(1))
        vm.onToggle(1)
        soulseek.failure = Outcome.Failure(AppError.Network)
        vm.onDownloadToNew("Nueva")
        runCurrent()
        assertEquals(setOf(1), vm.state.value.selection)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }

    @Test
    fun leavingOneSearchDoesNotStopItAndItCanBeOpenedAgain() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onModeChange(SearchMode.Words)
        search(vm, "solar")
        vm.onLeave()
        runCurrent()
        assertTrue(vm.state.value.isStart)
        val recent = vm.state.value.recent.single()
        assertEquals("solar", recent.prompt)

        vm.onModeChange(SearchMode.Described)
        vm.onPromptChange("otra cosa")
        vm.onOpen(recent)
        runCurrent()
        assertEquals("solar", vm.prompt.value)
        assertEquals(SearchMode.Words, vm.state.value.mode)
        assertEquals(1L, vm.state.value.search!!.id)
    }

    @Test
    fun goingBackBeforeItStartsStaysBack() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>().also { soulseek.gate = it }
        val vm = viewModel()
        search(vm, "solar")
        assertTrue(vm.state.value.opening)
        vm.onLeave()
        gate.complete(Unit)
        runCurrent()
        assertTrue(vm.state.value.isStart)
        assertEquals("it is among the recent ones", 1, vm.state.value.recent.size)
    }

    @Test
    fun whatCouldNotBeStartedKeepsTheWords() = runTest(main.dispatcher) {
        val vm = viewModel()
        soulseek.failure = Outcome.Failure(AppError.Network)
        search(vm, "solar")
        assertTrue(vm.state.value.isStart)
        assertEquals("solar", vm.prompt.value)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }

    @Test
    fun withoutConnectionItRecoversAlone() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "solar")
        soulseek.failure = Outcome.Failure(AppError.Network)
        advanceTimeBy(SoulseekViewModel.LOOK_EVERY)
        runCurrent()
        assertEquals(AppError.Network, vm.state.value.error)
        soulseek.failure = null
        advanceTimeBy(SoulseekViewModel.RETRY_EVERY)
        runCurrent()
        assertNull(vm.state.value.error)
    }

    @Test
    fun aSearchSurvivesTheAppBeingClosedInTheBackground() = runTest(main.dispatcher) {
        search(viewModel(), "solar")
        val again = viewModel()
        assertEquals("solar", again.prompt.value)
        assertEquals(1L, again.state.value.search!!.id)
    }

    @Test
    fun withoutTheModelTheUserPutsTheWords() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "un tema de colombo")
        vm.onUseWords()
        runCurrent()
        assertEquals(SearchMode.Words, vm.state.value.mode)
        assertTrue(vm.state.value.isStart)
        assertEquals("un tema de colombo", vm.prompt.value)
    }
}
