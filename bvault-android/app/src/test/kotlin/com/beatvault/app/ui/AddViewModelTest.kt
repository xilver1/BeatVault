package com.beatvault.app.ui

import com.beatvault.app.FakeDownloads
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.FakeUploads
import com.beatvault.app.FakeYouTubeRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.monitor
import com.beatvault.app.download
import com.beatvault.app.ui.add.AddViewModel
import com.beatvault.app.ui.add.SearchState
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.DownloadSummary
import com.beatvault.core.youtube.Video
import com.beatvault.core.youtube.SpotifyTrack
import com.beatvault.core.youtube.VideoList
import com.beatvault.core.youtube.spotifyVideoId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Milestone M12a: searching, choosing and downloading. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val a = "aaaaaaaaaaa"
    private val b = "bbbbbbbbbbb"
    private val youTube = FakeYouTubeRepository().apply { found = listOf(Video(a, "A"), Video(b, "B")) }
    private val downloads = FakeDownloads()
    private val uploads = FakeUploads()
    private val playlists = FakePlaylistRepository()
    private val offline = Outcome.Failure(AppError.Network)

    private fun url(id: String) = "https://www.youtube.com/watch?v=$id"

    private fun TestScope.viewModel() = AddViewModel(youTube, downloads, uploads, playlists, monitor()).also { vm ->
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
        assertEquals(UiMessage.DownloadsStarted(DownloadSummary(1)), vm.message.value)
        assertEquals("back to the sources", SearchState.None, vm.state.value.search)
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
        youTube.failure = offline
        vm.onDownload(null)
        runCurrent()
        assertEquals(setOf(a, b), vm.state.value.selection)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
        assertTrue(vm.state.value.search is SearchState.Found)

        youTube.failure = null
        vm.onDownload(null)
        runCurrent()
        assertEquals(listOf(url(a), url(b)), youTube.requests.map { it.url })
    }

    @Test
    fun whatIsAlreadyHereCannotBeChosen() = runTest(main.dispatcher) {
        youTube.downloadedBefore = setOf(a)
        downloads.list = listOf(download(b, DownloadStage.Downloading))
        val vm = viewModel()
        search(vm, "solar drift")
        assertEquals(VideoStatus.Owned, vm.state.value.statusOf(a))
        assertEquals(VideoStatus.Downloading, vm.state.value.statusOf(b))
        vm.onToggle(a)
        vm.onToggle(b)
        assertTrue(vm.state.value.selection.isEmpty())
    }

    @Test
    fun aFailedDownloadCanBeChosenAgain() = runTest(main.dispatcher) {
        downloads.list = listOf(download(a, DownloadStage.Failed))
        val vm = viewModel()
        search(vm, "solar drift")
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

    private val c = "ccccccccccc"
    private val playlistLink = "https://www.youtube.com/playlist?list=PL1"

    private fun aPlaylistOnYouTube() {
        youTube.list = Outcome.Success(VideoList("Set de verano", listOf(Video(a, "A"), Video(b, "B"), Video(c, "C"))))
    }

    @Test
    fun aPlaylistComesWithAllThereIsToDownloadChosen() = runTest(main.dispatcher) {
        aPlaylistOnYouTube()
        youTube.downloadedBefore = setOf(b)
        val vm = viewModel()
        search(vm, playlistLink)
        assertEquals("Set de verano", (vm.state.value.search as SearchState.Found).playlist)
        assertEquals(setOf(a, c), vm.state.value.selection)
        assertTrue("nothing is downloaded until asked", youTube.requests.isEmpty())

        vm.onToggleAll()
        runCurrent()
        assertTrue(vm.state.value.selection.isEmpty())
        vm.onToggle(c)
        vm.onToggleAll()
        runCurrent()
        assertEquals(setOf(a, c), vm.state.value.selection)
    }

    @Test
    fun whatIsAlreadyHereJoinsTheNewPlaylistInItsPlace() = runTest(main.dispatcher) {
        aPlaylistOnYouTube()
        youTube.downloadedBefore = setOf(b)
        youTube.summary = DownloadSummary(started = 1, reused = 1)
        val vm = viewModel()
        search(vm, playlistLink)
        vm.onToggle(c) // not this one
        vm.onDownloadToNew("Verano")
        runCurrent()
        assertEquals("in the order of the playlist", listOf(url(a), url(b)), youTube.requests.map { it.url })
        assertEquals(UiMessage.DownloadsStarted(DownloadSummary(1, 1)), vm.message.value)
        assertEquals(SearchState.None, vm.state.value.search)
    }

    @Test
    fun aSpotifyPlaylistIsDownloadedFromYouTubeInItsOrder() = runTest(main.dispatcher) {
        val track = { id: String, title: String ->
            Video(spotifyVideoId(id.repeat(22)), title, "Dúo", 200.0, SpotifyTrack(title, listOf("Dúo"), 200_000, null))
        }
        val (uno, dos, tres) = listOf(track("a", "Uno"), track("b", "Dos"), track("c", "Tres"))
        youTube.spotify = Outcome.Success(VideoList("Perreo", listOf(uno, dos, tres)))
        youTube.downloadedBefore = setOf(dos.id)
        val vm = viewModel()
        search(vm, "Escucha Perreo en Spotify https://open.spotify.com/playlist/37i9dQZF1DX6J5NfMJS675?si=x")
        assertEquals(listOf("https://open.spotify.com/playlist/37i9dQZF1DX6J5NfMJS675"), youTube.spotifyAsked)
        assertEquals("Perreo", (vm.state.value.search as SearchState.Found).playlist)
        assertEquals("what is here is not downloaded again", setOf(uno.id, tres.id), vm.state.value.selection)

        vm.onDownloadToNew("Perreo")
        runCurrent()
        assertEquals(
            "the one already here goes along, to take its place",
            listOf("a", "b", "c").map { "https://open.spotify.com/track/" + it.repeat(22) },
            youTube.requests.map { it.url },
        )
    }

    @Test
    fun withoutAPlaylistToJoinOnlyTheChosenOnesAreAskedFor() = runTest(main.dispatcher) {
        aPlaylistOnYouTube()
        youTube.downloadedBefore = setOf(b)
        val vm = viewModel()
        search(vm, playlistLink)
        vm.onDownload(null)
        runCurrent()
        assertEquals(listOf(url(a), url(c)), youTube.requests.map { it.url })
    }

    @Test
    fun aPlaylistThatCannotBeSeenSaysSo() = runTest(main.dispatcher) {
        youTube.list = Outcome.Failure(AppError.YouTubeSignIn)
        val vm = viewModel()
        search(vm, playlistLink)
        assertEquals(SearchState.Failed(AppError.YouTubeSignIn), vm.state.value.search)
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
    fun youTubeOpensForWhatIsSharedAndClosesOnceItIsOnItsWay() = runTest(main.dispatcher) {
        val vm = viewModel()
        assertFalse(vm.state.value.youTubeOpen)
        vm.onShared("https://youtu.be/$a")
        runCurrent()
        assertTrue(vm.state.value.youTubeOpen)
        vm.onDownload(null)
        runCurrent()
        assertFalse("back to the sources", vm.state.value.youTubeOpen)
    }

    @Test
    fun filesAreUploadedToThePlaylist() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onFilesChosen(listOf("content://a"), "Verano")
        assertEquals(listOf(listOf("content://a") to "Verano"), uploads.started)
    }
}
