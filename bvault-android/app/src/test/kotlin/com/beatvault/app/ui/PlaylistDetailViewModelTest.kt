package com.beatvault.app.ui

import androidx.lifecycle.SavedStateHandle
import com.beatvault.app.FakeMusicPlayer
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.track
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.playlists.PlaylistDetailViewModel
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistDetailViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val player = FakeMusicPlayer()
    private val repository = FakePlaylistRepository(
        mapOf(
            Playlist("p", "Techno", 3) to listOf(
                track("a", durationSecs = 300.0),
                track("b", durationSecs = 65.5),
                track("c", durationSecs = null, bpm = null, status = AnalysisStatus.Pending),
            ),
            Playlist("q", "House", 0) to emptyList(),
        ),
    )

    private fun TestScope.viewModel() =
        PlaylistDetailViewModel(SavedStateHandle(mapOf("id" to "p")), repository, player).also {
            backgroundScope.launch { it.state.collect {} }
            advanceUntilIdle()
        }

    @Test
    fun summarisesTheSet() = runTest(main.dispatcher) {
        val state = viewModel().state.value
        assertEquals("Techno", state.playlist?.name)
        assertEquals(365.5, state.totalSecs, 0.0)
        assertEquals(1, state.unanalyzedCount)
        assertEquals(listOf("House"), state.otherNames)
    }

    @Test
    fun removesTheSelection() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onToggle("a")
        vm.onToggle("c")
        advanceUntilIdle()
        vm.onRemoveSelection()
        advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.tracks.map { it.hash })
        assertTrue(vm.state.value.selection.isEmpty())
        assertEquals(UiMessage.RemovedFromPlaylist(2), vm.message.value)
    }

    @Test
    fun deletingEndsWithThePlaylistGone() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onDelete()
        advanceUntilIdle()
        assertTrue(vm.state.value.loaded)
        assertNull(vm.state.value.playlist)
    }

    @Test
    fun aFailedDeleteKeepsThePlaylist() = runTest(main.dispatcher) {
        val vm = viewModel()
        repository.failure = Outcome.Failure(AppError.Network)
        vm.onDelete()
        advanceUntilIdle()
        assertNotNull(vm.state.value.playlist)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
    }

    @Test
    fun aNameTakenMeanwhileIsExplained() = runTest(main.dispatcher) {
        val vm = viewModel()
        repository.failure = Outcome.Failure(AppError.Conflict("server text in English"))
        vm.onRename("House")
        advanceUntilIdle()
        assertEquals(UiMessage.PlaylistNameTaken, vm.message.value)
    }

    @Test
    fun aPlaylistDeletedElsewhereTriggersAListRefresh() = runTest(main.dispatcher) {
        val vm = viewModel()
        repository.failure = Outcome.Failure(AppError.NotFound)
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(1, repository.listRefreshes)
    }

    @Test
    fun playsThePlaylistInItsOrder() = runTest(main.dispatcher) {
        val vm = viewModel()
        val hashes = vm.state.value.tracks.map { it.hash }
        vm.onPlay(hashes.last())
        advanceUntilIdle()
        assertEquals(listOf(hashes to hashes.last()), player.played)
        assertEquals(hashes.last(), vm.state.value.playing)
    }
}
