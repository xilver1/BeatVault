package com.beatvault.app.ui

import com.beatvault.app.FakeMusicPlayer
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.playing
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.player.PlayerViewModel
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.player.Waveform
import com.beatvault.core.player.Waveforms
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val player = FakeMusicPlayer()
    private val playlists = FakePlaylistRepository()
    private val waveforms = object : Waveforms {
        val pending = mutableMapOf<String, CompletableDeferred<Waveform?>>()
        override suspend fun waveform(hash: String) = pending.getOrPut(hash) { CompletableDeferred() }.await()
    }

    private fun TestScope.viewModel() = PlayerViewModel(player, waveforms, playlists).also {
        backgroundScope.launch { it.positionMs.collect {} }
        backgroundScope.launch { it.waveform.collect {} }
        runCurrent()
    }

    private fun flat(height: Float) = listOf(height).let { Waveform(it, it, it, it) }

    @Test
    fun thePositionMovesOnlyWhilePlaying() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.positionMs = 5_000
        player.state.value = playing("a").copy(positionMs = 5_000)
        runCurrent()
        assertEquals(5_000, vm.positionMs.value)

        player.positionMs = 5_300
        advanceTimeBy(300)
        assertEquals(5_300, vm.positionMs.value)

        player.state.value = player.state.value.copy(isPlaying = false, positionMs = 5_400)
        player.positionMs = 9_999
        advanceTimeBy(2_000)
        assertEquals(5_400, vm.positionMs.value)

        // Moved while paused.
        player.state.value = player.state.value.copy(positionMs = 60_000)
        runCurrent()
        assertEquals(60_000, vm.positionMs.value)
    }

    @Test
    fun neverShowsAnotherTracksWaveform() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        waveforms.pending.getValue("a").complete(flat(1f))
        runCurrent()
        assertEquals(flat(1f), vm.waveform.value)

        player.state.value = playing("b")
        runCurrent()
        assertNull(vm.waveform.value)
        waveforms.pending.getValue("b").complete(flat(0.5f))
        runCurrent()
        assertEquals(flat(0.5f), vm.waveform.value)
    }

    @Test
    fun seeksToAFractionOfTheTrack() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onSeek(0.5f) // nothing playing
        player.state.value = playing("a", durationMs = 200_000)
        vm.onSeek(0.25f)
        assertEquals(listOf(50_000L), player.seeks)
    }

    @Test
    fun whatIsPlayingGoesToAPlaylist() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        vm.onAddTo("Techno")
        runCurrent()
        assertEquals(listOf("Techno" to setOf("a")), playlists.added)
        assertEquals(UiMessage.AddedToPlaylist(1, "Techno"), vm.message.value)

        playlists.failure = Outcome.Failure(AppError.Network)
        vm.onAddTo("Techno")
        runCurrent()
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }
}
