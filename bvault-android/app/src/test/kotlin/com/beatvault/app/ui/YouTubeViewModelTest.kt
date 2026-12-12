package com.beatvault.app.ui

import com.beatvault.app.FakeYouTubeRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.SharedText
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.youtube.YouTubeUiState
import com.beatvault.app.ui.youtube.YouTubeViewModel
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.YouTubeAccount
import com.beatvault.core.youtube.YouTubePlaylist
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

/** Milestone M12b: the YouTube account and its playlists. */
@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val techno = YouTubePlaylist("Techno", "https://www.youtube.com/playlist?list=PL1", 12)
    private val youTube = FakeYouTubeRepository()
    private val shared = SharedText()
    private val account = object : YouTubeAccount {
        var status: Outcome<YouTubeAccount.Status> = Outcome.Success(YouTubeAccount.Status.Missing)
        var answer: Outcome<Unit> = Outcome.Success(Unit)
        val given = mutableListOf<String>()

        override suspend fun status() = status
        override suspend fun connect(cookiesTxt: String) = answer.also {
            if (it is Outcome.Success) {
                given += cookiesTxt
                status = Outcome.Success(YouTubeAccount.Status.Connected)
            }
        }
        override suspend fun disconnect() = answer.also { status = Outcome.Success(YouTubeAccount.Status.Missing) }
    }

    private fun TestScope.viewModel() = YouTubeViewModel(account, youTube, shared).also { runCurrent() }

    @Test
    fun signingInHandsTheSessionOverOnce() = runTest(main.dispatcher) {
        val vm = viewModel()
        assertEquals(YouTubeUiState.Disconnected(expired = false), vm.state.value)

        assertFalse("still on Google's page", vm.onBrowserCookies("YSC=1"))
        youTube.mine = Outcome.Success(listOf(techno))
        assertTrue(vm.onBrowserCookies("YSC=1; SAPISID=s; LOGIN_INFO=l"))
        runCurrent()
        assertTrue(account.given.single().contains("SAPISID\ts"))
        assertEquals(YouTubeUiState.Connected(listOf(techno)), vm.state.value)
        assertEquals(UiMessage.YouTubeConnected, vm.message.value)
    }

    @Test
    fun onlyYouTubeKnowsWhetherTheSessionIsStillGood() = runTest(main.dispatcher) {
        account.status = Outcome.Success(YouTubeAccount.Status.Connected)
        assertEquals(YouTubeUiState.Disconnected(expired = true), viewModel().state.value)

        // Once taken for expired, but it works: YouTube was only being cautious.
        account.status = Outcome.Success(YouTubeAccount.Status.Expired)
        youTube.mine = Outcome.Success(listOf(techno))
        assertEquals(YouTubeUiState.Connected(listOf(techno)), viewModel().state.value)
    }

    @Test
    fun aFailureIsNotADisconnection() = runTest(main.dispatcher) {
        account.status = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        assertEquals(YouTubeUiState.Failed(AppError.Network), vm.state.value)

        account.status = Outcome.Success(YouTubeAccount.Status.Connected)
        youTube.mine = Outcome.Success(listOf(techno))
        vm.load()
        runCurrent()
        assertEquals(YouTubeUiState.Connected(listOf(techno)), vm.state.value)

        account.answer = Outcome.Failure(AppError.Network)
        vm.onDisconnect()
        runCurrent()
        assertEquals("still connected", YouTubeUiState.Connected(listOf(techno)), vm.state.value)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }

    @Test
    fun aFileMustHaveAnAccountInIt() = runTest(main.dispatcher) {
        val vm = viewModel()
        for (file in listOf(null, "hola")) {
            vm.onCookiesFile(file)
            assertEquals(UiMessage.NotYouTubeCookies, vm.message.value)
            vm.onMessageShown()
        }
        assertTrue(account.given.isEmpty())
        vm.onCookiesFile(".youtube.com\tTRUE\t/\tTRUE\t0\tSAPISID\ts")
        runCurrent()
        assertEquals(1, account.given.size)
        assertNull("YouTube refused them: the screen says so", vm.message.value)
        assertEquals(YouTubeUiState.Disconnected(expired = true), vm.state.value)
    }

    @Test
    fun aPlaylistOpensInTheAddScreen() = runTest(main.dispatcher) {
        viewModel().onOpenPlaylist(techno)
        assertEquals(techno.url, shared.pending.value)
    }
}
