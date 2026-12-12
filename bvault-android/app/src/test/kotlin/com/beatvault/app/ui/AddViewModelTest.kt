package com.beatvault.app.ui

import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.FakeYouTubeRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.download
import com.beatvault.app.ui.add.AddViewModel
import com.beatvault.app.ui.add.SearchState
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.DownloadStage
import com.beatvault.core.youtube.Video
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

/** Milestone M12a: searching, choosing, downloading and following the downloads. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val a = "aaaaaaaaaaa"
    private val b = "bbbbbbbbbbb"
    private val youTube = FakeYouTubeRepository().apply { found = listOf(Video(a, "A"), Video(b, "B")) }
    private val playlists = FakePlaylistRepository()
    private val offline = Outcome.Failure(AppError.Network)

    private fun url(id: String) = "https://www.youtube.com/watch?v=$id"

    private fun TestScope.viewModel() = AddViewModel(youTube, playlists).also { vm ->
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
    }

    private fun TestScope.search(vm: AddViewModel, text: String) {
        vm.onQueryChange(text)
        vm.onSearch()
        runCurrent()
    }

    @Test
    fun chosenResultsAreDownloadedIntoThePlaylist() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "solar drift")
        assertEquals(SearchState.Found(youTube.found), vm.state.value.search)
        vm.onToggle(a)
        vm.onToggle(b)
        vm.onToggle(b)
        vm.onDownload(Playlist("p1", "Techno", 0))
        runCurrent()

        assertEquals(listOf(FakeYouTubeRepository.Request(url(a), "A", listOf("p1"))), youTube.requests)
        assertEquals(UiMessage.DownloadsStarted(1), vm.message.value)
        assertEquals("back to the downloads", SearchState.None, vm.state.value.search)
        assertEquals("", vm.query.value)
    }

    @Test
    fun aNewPlaylistIsCreatedOnceForAllOfThem() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "solar drift")
        vm.onToggle(a)
        vm.onToggle(b)
        vm.onDownloadToNew("Fresh")
        runCurrent()
        assertEquals(listOf("Fresh" to emptySet<String>()), playlists.added)
        assertEquals(listOf(listOf("Fresh"), listOf("Fresh")), youTube.requests.map { it.playlistIds })
    }

    @Test
    fun whatCouldNotBeAskedForStaysSelected() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "solar drift")
        vm.onToggle(a)
        vm.onToggle(b)
        youTube.refused = url(b) to offline
        vm.onDownload(null)
        runCurrent()
        assertEquals(setOf(b), vm.state.value.selection)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)

        youTube.refused = null
        vm.onDownload(null)
        runCurrent()
        assertEquals("neither is asked for twice", listOf(url(a), url(b)), youTube.requests.map { it.url })
    }

    @Test
    fun whatIsAlreadyHereCannotBeChosen() = runTest(main.dispatcher) {
        youTube.downloadedBefore = setOf(a)
        youTube.downloads = listOf(download(b, DownloadStage.Downloading))
        val vm = viewModel()
        backgroundScope.launch { vm.followDownloads() }
        search(vm, "solar drift")
        assertEquals(VideoStatus.Owned, vm.state.value.statusOf(a))
        assertEquals(VideoStatus.Downloading, vm.state.value.statusOf(b))
        vm.onToggle(a)
        vm.onToggle(b)
        assertTrue(vm.state.value.selection.isEmpty())
    }

    @Test
    fun aFailedDownloadCanBeChosenAgain() = runTest(main.dispatcher) {
        youTube.downloads = listOf(download(a, DownloadStage.Failed))
        val vm = viewModel()
        backgroundScope.launch { vm.followDownloads() }
        runCurrent()
        assertEquals(VideoStatus.New, vm.state.value.statusOf(a))
    }

    @Test
    fun aLinkIsReadyToDownloadBeforeItsTitleArrives() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>().also { youTube.gate = it }
        val vm = viewModel()
        search(vm, "https://youtu.be/$a?si=x")
        assertEquals(SearchState.Found(listOf(Video(a))), vm.state.value.search)
        assertEquals(setOf(a), vm.state.value.selection)

        gate.complete(Unit)
        runCurrent()
        assertEquals(SearchState.Found(listOf(Video(a, "A"))), vm.state.value.search)
        assertEquals("still chosen", setOf(a), vm.state.value.selection)
    }

    @Test
    fun aLinkToSomethingAlreadyDownloadedIsNotChosen() = runTest(main.dispatcher) {
        youTube.downloadedBefore = setOf(a)
        val vm = viewModel()
        search(vm, "https://youtu.be/$a")
        assertTrue(vm.state.value.selection.isEmpty())
        assertEquals(VideoStatus.Owned, vm.state.value.statusOf(a))
    }

    @Test
    fun aWholePlaylistIsNotDownloadedByAccident() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "https://www.youtube.com/playlist?list=PL1")
        assertEquals(SearchState.PlaylistLink, vm.state.value.search)
        vm.onDownload(null)
        runCurrent()
        assertTrue(youTube.requests.isEmpty())
    }

    @Test
    fun sharedLinksAreOpenedAndOtherTextIsLeftToEdit() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onShared("Mira esto https://youtu.be/$a?si=x")
        runCurrent()
        assertEquals(setOf(a), vm.state.value.selection)

        vm.onShared("Solar Drift de Nadie https://www.shazam.com/track/1")
        runCurrent()
        assertEquals("Solar Drift de Nadie", vm.query.value)
        assertEquals(SearchState.None, vm.state.value.search)
    }

    @Test
    fun leavingASearchDiscardsItsAnswer() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>().also { youTube.gate = it }
        val vm = viewModel()
        search(vm, "solar drift")
        assertEquals(SearchState.Running, vm.state.value.search)
        vm.onLeaveSearch()
        gate.complete(Unit)
        runCurrent()
        assertEquals(SearchState.None, vm.state.value.search)
    }

    @Test
    fun aFailedSearchSaysWhy() = runTest(main.dispatcher) {
        youTube.failure = offline
        val vm = viewModel()
        search(vm, "solar drift")
        assertEquals(SearchState.Failed(AppError.Network), vm.state.value.search)
        assertNull("the screen already says it", vm.message.value)
    }

    @Test
    fun downloadsAreFollowedWhileTheyMoveAndNotAfter() = runTest(main.dispatcher) {
        val vm = viewModel()
        youTube.downloads = listOf(download(a, DownloadStage.Queued))
        val following = backgroundScope.launch { vm.followDownloads() }
        runCurrent()
        for (stage in listOf(DownloadStage.Downloading, DownloadStage.Analyzing, DownloadStage.Ready)) {
            youTube.downloads = listOf(download(a, stage))
            advanceTimeBy(AddViewModel.POLL_EVERY)
            runCurrent()
            assertEquals(stage, vm.state.value.downloads!!.single().stage)
        }
        val looks = youTube.looks
        advanceTimeBy(AddViewModel.POLL_EVERY * 100)
        assertEquals("nothing left to follow", looks, youTube.looks)

        vm.onRefresh()
        runCurrent()
        assertEquals(looks + 1, youTube.looks)

        youTube.downloads = listOf(download(a, DownloadStage.Queued))
        vm.onRefresh()
        runCurrent()
        following.cancel() // the screen went out of sight
        val seen = youTube.looks
        advanceTimeBy(AddViewModel.POLL_EVERY * 10)
        assertEquals(seen, youTube.looks)
    }

    @Test
    fun offlineKeepsTheListAndRecoversAlone() = runTest(main.dispatcher) {
        youTube.downloads = listOf(download(a, DownloadStage.Downloading))
        val vm = viewModel()
        backgroundScope.launch { vm.followDownloads() }
        runCurrent()
        youTube.failure = offline
        advanceTimeBy(AddViewModel.POLL_EVERY)
        runCurrent()
        assertEquals(AppError.Network, vm.state.value.downloadsError)
        assertEquals(1, vm.state.value.downloads!!.size)

        youTube.failure = null
        advanceTimeBy(AddViewModel.RETRY_EVERY)
        runCurrent()
        assertNull(vm.state.value.downloadsError)
    }

    @Test
    fun retryAsksForTheSameThing() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onRetry(download(a, DownloadStage.Failed, "p1", "p2"))
        runCurrent()
        assertEquals(listOf(FakeYouTubeRepository.Request(url(a), "Video $a", listOf("p1", "p2"))), youTube.requests)
    }
}
