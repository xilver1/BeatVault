package com.beatvault.app.ui

import com.beatvault.app.FakeMusicPlayer
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.FakeScrubber
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.playing
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.player.PlayerViewModel
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.Marks
import com.beatvault.core.marks.MarksRepository
import com.beatvault.core.marks.TrackMarks
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.player.Waveform
import com.beatvault.core.player.Waveforms
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val player = FakeMusicPlayer()
    private val scrubber = FakeScrubber()
    private val playlists = FakePlaylistRepository()
    private val waveforms = object : Waveforms {
        val pending = mutableMapOf<String, CompletableDeferred<Waveform?>>()
        override suspend fun waveform(hash: String) = pending.getOrPut(hash) { CompletableDeferred() }.await()
    }

    private fun TestScope.viewModel() = PlayerViewModel(player, waveforms, playlists, marks, { sent++ }, scrubber).also {
        backgroundScope.launch { it.positionMs.collect {} }
        backgroundScope.launch { it.waveform.collect {} }
        backgroundScope.launch { it.marks.collect {} }
        backgroundScope.launch { it.canUndo.collect {} }
        runCurrent()
    }

    private var sent = 0
    private val marks = object : MarksRepository {
        val all = MutableStateFlow(mapOf("a" to TrackMarks(analyzed = Grid(120.0, 100.0), playerLagMs = 20.0)))
        override fun marks(hash: String) = all.map { it[hash] }
        override suspend fun refresh(hash: String): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun edit(hash: String, change: (TrackMarks) -> Marks): TrackMarks {
            val old = all.value[hash] ?: TrackMarks()
            all.value += hash to old.copy(marks = change(old))
            return old
        }
        override suspend fun sync(): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun clear() = Unit
    }
    private val now get() = marks.all.value.getValue("a").marks

    @Test
    fun thePositionFollowsThePlayer() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.positionMs = 5_000
        player.state.value = playing("a").copy(positionMs = 5_000)
        runCurrent()
        assertEquals(5_000, vm.positionMs.value)

        player.positionMs = 5_300
        advanceTimeBy(300)
        assertEquals(5_300, vm.positionMs.value)

        // Moved while paused.
        player.state.value = player.state.value.copy(isPlaying = false, positionMs = 60_000)
        player.positionMs = 60_000
        runCurrent()
        assertEquals(60_000, vm.positionMs.value)
    }

    @Test
    fun neverShowsAnotherTracksWaveform() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        val (first, second) = List(2) { Waveform(ByteArray(2)) }
        waveforms.pending.getValue("a").complete(first)
        runCurrent()
        assertSame(first, vm.waveform.value)

        player.state.value = playing("b")
        runCurrent()
        assertNull(vm.waveform.value)
        waveforms.pending.getValue("b").complete(second)
        runCurrent()
        assertSame(second, vm.waveform.value)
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

    @Test
    fun cuesGoToTheBeatAndAreJumpedTo() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        player.positionMs = 1_200 // 1220 for the marks; the beats are at 1100 and 1600
        vm.onCue(1)
        vm.onToggleSnap()
        vm.onCue(2)
        runCurrent()
        assertEquals(listOf(Cue(1, 1_100.0), Cue(2, 1_220.0)), now.cues)
        assertEquals(2, sent)

        vm.onCue(1)
        assertEquals(listOf(1_080L), player.seeks)
        vm.onJump(-1)
        vm.onJump(4)
        assertEquals(listOf(700L, 3_200L), player.seeks.drop(1))

        vm.onChangeCue(2, 0x2A, "  Drop ")
        player.positionMs = 2_000
        vm.onMoveCueHere(2)
        vm.onDeleteCue(1)
        runCurrent()
        assertEquals(listOf(Cue(2, 2_020.0, 0x2A, "Drop")), now.cues)
    }

    @Test
    fun theMusicFollowsTheFingerAndGoesOnAfterwards() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        // A touch is not a drag: the music doesn't stop.
        vm.onScrub(5_000.0)
        vm.onScrub(null)
        assertEquals(true, player.state.value.isPlaying)
        assertEquals(emptyList<String>(), scrubber.done)

        vm.onScrub(5_000.0)
        vm.onScrub(4_990.0)
        assertEquals(false, player.state.value.isPlaying)
        vm.onScrub(1_120.0)
        // With another finger, a cue where the needle is, and not where the player stayed.
        vm.onCue(1)
        runCurrent()
        assertEquals(listOf(Cue(1, 1_100.0)), now.cues)
        vm.onScrub(null)
        assertEquals(listOf("start a 4970.0 true", "move 1100.0", "stop"), scrubber.done)
        assertEquals(true, player.state.value.isPlaying)

        // If it was paused, it stays so.
        player.setPlaying(false)
        listOf(100.0, 200.0, null).forEach { vm.onScrub(it, exact = false) }
        assertEquals(false, player.state.value.isPlaying)
    }

    @Test
    fun theGridIsMovedAndEveryChangeUndone() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        assertEquals(false, vm.canUndo.value)
        player.positionMs = 480
        vm.onDownbeatHere()
        vm.onShiftGrid(-10.0)
        vm.onMultiplyTempo(0.5)
        vm.onTempo(9_000.0) // impossible: nothing happens
        runCurrent()
        assertEquals(Grid(60.0, 490.0), now.grid)
        vm.onResetGrid()
        runCurrent()
        assertNull(now.grid)

        val steps = List(4) { vm.onUndo(); runCurrent(); now.grid }
        assertEquals(listOf(Grid(60.0, 490.0), Grid(120.0, 490.0), Grid(120.0, 500.0), null), steps)
        assertEquals(false, vm.canUndo.value)
        // What is undone is of this track only.
        vm.onDownbeatHere()
        player.state.value = playing("b")
        runCurrent()
        assertEquals(false, vm.canUndo.value)
    }

    @Test
    fun whatIsShownWhilePausedIsWhatIsMarked() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a").copy(isPlaying = false, positionMs = 5_000)
        runCurrent()
        player.positionMs = 4_900 // where it really stopped
        advanceTimeBy(300)
        assertEquals(4_900, vm.positionMs.value)
        assertEquals(4_920.0, vm.markTime(), 0.0)
    }

    @Test
    fun anotherDownbeatFartherOnSaysTheTempo() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        player.positionMs = 480
        vm.onDownbeatHere()
        // Ten bars on, where at 120 it would be at 20500.
        player.positionMs = 19_980
        vm.onDownbeatAlsoHere()
        runCurrent()
        assertEquals(500.0, now.grid!!.downbeatMs, 0.0)
        assertEquals(123.0769, now.grid!!.bpm, 0.0)
        vm.onUndo()
        runCurrent()
        assertEquals(Grid(120.0, 500.0), now.grid)
    }

    @Test
    fun tappingSaysTheTempoAndIsUndoneAtOnce() = runTest(main.dispatcher) {
        val vm = viewModel()
        player.state.value = playing("a")
        runCurrent()
        listOf(0L, 400, 805, 1_200).forEach(vm::onTapTempo)
        runCurrent()
        assertEquals(150.0, now.grid!!.bpm, 0.0)
        assertEquals(100.0, now.grid!!.downbeatMs, 0.0)
        vm.onTapTempo(1_500)
        runCurrent()
        assertEquals(160.0, now.grid!!.bpm, 0.0)
        // After a pause it starts again.
        listOf(9_000L, 9_500, 10_000).forEach(vm::onTapTempo)
        runCurrent()
        assertEquals(160.0, now.grid!!.bpm, 0.0)
        vm.onUndo()
        runCurrent()
        assertNull(now.grid)
    }
}
