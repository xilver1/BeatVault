package com.beatvault.app.ui

import com.beatvault.app.FakeYouTubeRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.SharedText
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.youtube.YouTubeUiState
import com.beatvault.app.ui.youtube.YouTubeViewModel
import com.beatvault.core.google.GoogleAccount
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.YouTubeAccount
import com.beatvault.core.youtube.YouTubePlaylist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The user's YouTube playlists, and the session lent for downloading. */
@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val techno = YouTubePlaylist("Techno", "https://www.youtube.com/playlist?list=PL1", 12)
    private val youTube = FakeYouTubeRepository()
    private val shared = SharedText()
    private var timesInFront = 0

    private val google = object : GoogleAccount {
        var connected = false

        /** What the user answers on Google's page, when they do. */
        var answer = CompletableDeferred<Outcome<Unit>>()

        override suspend fun isConnected() = connected
        override suspend fun connect(open: (String) -> Unit, comeBack: suspend () -> Unit): Outcome<Unit> {
            open("https://google/permiso")
            val result = answer.await()
            comeBack()
            return result.also { connected = it is Outcome.Success }
        }
        override suspend fun disconnect() { connected = false }
    }

    private val session = object : YouTubeAccount {
        var status: Outcome<YouTubeAccount.Status> = Outcome.Success(YouTubeAccount.Status.Missing)
        var answer: Outcome<Unit> = Outcome.Success(Unit)
        val given = mutableListOf<String>()

        override suspend fun status() = status
        override suspend fun connect(cookiesTxt: String) = answer.also { given += cookiesTxt }
        override suspend fun disconnect() = answer
    }

    private fun TestScope.viewModel() = YouTubeViewModel(google, youTube, session, shared) { timesInFront++ }.also { runCurrent() }

    @Test
    fun givingPermissionListsThePlaylists() = runTest(main.dispatcher) {
        youTube.mine = Outcome.Success(listOf(techno))
        val vm = viewModel()
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)

        vm.onConnect()
        runCurrent()
        assertEquals(YouTubeUiState.Asking, vm.state.value)
        assertEquals("https://google/permiso", vm.page.value)
        vm.onPageOpened(true)
        assertNull("opened once", vm.page.value)
        vm.onOpenPageAgain()
        assertEquals("https://google/permiso", vm.page.value)
        vm.onPageOpened(true)

        google.answer.complete(Outcome.Success(Unit))
        runCurrent()
        assertEquals(YouTubeUiState.Connected(listOf(techno)), vm.state.value)
        assertEquals(UiMessage.YouTubeConnected, vm.message.value)
        assertEquals("the browser is left behind", 1, timesInFront)

        vm.onDisconnect()
        runCurrent()
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)
    }

    @Test
    fun notGivingItLeavesThingsAsTheyWere() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onConnect()
        runCurrent()
        google.answer.complete(Outcome.Failure(AppError.GoogleDenied))
        runCurrent()
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)
        assertEquals(UiMessage.Failed(AppError.GoogleDenied), vm.message.value)
        assertEquals(1, timesInFront)

        // Back without answering.
        google.answer = CompletableDeferred()
        vm.onMessageShown()
        vm.onConnect()
        runCurrent()
        vm.load()
        runCurrent()
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)
        google.answer.complete(Outcome.Success(Unit))
        runCurrent()
        assertFalse("it was called off", google.connected)
        assertNull(vm.message.value)

        google.answer = CompletableDeferred()
        vm.onConnect()
        runCurrent()
        vm.onPageOpened(false)
        runCurrent()
        assertEquals(UiMessage.NoBrowser, vm.message.value)
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)
    }

    @Test
    fun aPermissionThatRanOutIsNotAFailure() = runTest(main.dispatcher) {
        google.connected = true
        assertEquals(YouTubeUiState.Disconnected(expired = true), viewModel().state.value)

        youTube.mine = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        assertEquals(YouTubeUiState.Failed(AppError.Network), vm.state.value)
        youTube.mine = Outcome.Success(listOf(techno))
        vm.load()
        runCurrent()
        assertEquals(YouTubeUiState.Connected(listOf(techno)), vm.state.value)
    }

    @Test
    fun anyPlaylistOpensInTheAddScreen() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onOpenPlaylist(techno)
        assertEquals(techno.url, shared.pending.value)
        shared.taken()

        assertFalse(vm.onOpenLink("techno"))
        assertNull(shared.pending.value)
        assertTrue("without connecting anything", vm.onOpenLink("https://youtu.be/aaaaaaaaaaa?list=PL2&si=x"))
        assertEquals("https://www.youtube.com/playlist?list=PL2", shared.pending.value)
    }

    @Test
    fun aSessionIsLentAndTakenBack() = runTest(main.dispatcher) {
        val vm = viewModel()
        for (file in listOf(null, "hola")) {
            vm.onCookiesFile(file)
            assertEquals(UiMessage.NotYouTubeCookies, vm.message.value)
            vm.onMessageShown()
        }
        assertTrue(session.given.isEmpty())
        vm.onCookiesFile(".youtube.com\tTRUE\t/\tTRUE\t0\tSAPISID\ts")
        runCurrent()
        assertEquals(1, session.given.size)
        assertTrue(vm.lent.value)
        assertEquals(UiMessage.YouTubeSessionLent, vm.message.value)

        session.answer = Outcome.Failure(AppError.Network)
        vm.onTakeBack()
        runCurrent()
        assertTrue("still there", vm.lent.value)
        session.answer = Outcome.Success(Unit)
        vm.onTakeBack()
        runCurrent()
        assertFalse(vm.lent.value)

        session.status = Outcome.Success(YouTubeAccount.Status.Expired)
        assertTrue(viewModel().lent.value)
    }
}
