package com.beatvault.app.ui

import com.beatvault.app.FakeDownloads
import com.beatvault.app.FakeSpotifyImports
import com.beatvault.app.importTrack
import com.beatvault.app.ui.downloads.DownloadsTab
import com.beatvault.app.ui.downloads.Elsewhere
import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.Lane
import com.beatvault.app.FakeUploads
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.download
import com.beatvault.app.monitor
import com.beatvault.app.ui.downloads.DownloadGroup
import com.beatvault.app.ui.downloads.DownloadOrder
import com.beatvault.app.ui.downloads.DownloadsViewModel
import com.beatvault.app.ui.downloads.arrange
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Track
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.upload.FileUpload
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

/** The Downloads tab: following what is on its way, and the orders of the history. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsTest {
    @get:Rule val main = MainDispatcherRule()

    private val downloads = FakeDownloads()
    private val uploads = FakeUploads()

    private val imports = FakeSpotifyImports()

    private fun TestScope.viewModel() = DownloadsViewModel(downloads, uploads, monitor(), imports).also { vm ->
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
    }

    private fun TestScope.follow(vm: DownloadsViewModel) = backgroundScope.launch { vm.follow() }.also { runCurrent() }

    @Test
    fun whatWaitsForASoulseekUserHasItsOwnTab() = runTest {
        val waiting = download("w", DownloadStage.Waiting).copy(
            source = DownloadSource.Soulseek,
            chosenIn = Download.ImportRef("i1", 0),
        )
        val manual = download("m", DownloadStage.Waiting).copy(source = DownloadSource.Soulseek)
        downloads.list = listOf(waiting, manual, download("a", DownloadStage.Ready))
        val vm = viewModel()
        follow(vm)
        assertEquals(listOf(waiting, manual), vm.state.value.waiting)
        vm.onTabChange(DownloadsTab.Waiting)
        runCurrent()
        assertEquals(DownloadsTab.Waiting, vm.state.value.tab)

        // From YouTube, with the video its import heard to be the recording.
        imports.import = imports.import.copy(tracks = listOf(importTrack(0)))
        vm.onFromYouTube(waiting)
        runCurrent()
        assertEquals(listOf<Choice>(Choice.YouTube(0, "video0xxxxx")), imports.plans.single().third)
        // Without one, the import opens there, to choose.
        imports.import = imports.import.copy(tracks = listOf(importTrack(0, youTube = Lane.NotFound)))
        vm.onFromYouTube(waiting)
        runCurrent()
        assertEquals(Elsewhere.Import("i1", 0), vm.elsewhere.value)
        vm.onElsewhereOpened()
        vm.onFindAnother(manual)
        assertEquals(Elsewhere.Soulseek("Video m"), vm.elsewhere.value)

        vm.onCancel(manual)
        runCurrent()
        assertEquals(listOf(manual.jobId), downloads.cancelled)
    }

    @Test
    fun theRestOfTheAppHearsOfThoseAskedForElsewhere() = runTest {
        val monitor = monitor(downloads)
        backgroundScope.launch { monitor.follow() }
        val vm = DownloadsViewModel(downloads, uploads, monitor, imports)
        runCurrent()
        assertNull(monitor.now)
        downloads.list = listOf(download("a", DownloadStage.Queued))
        follow(vm)
        assertEquals(1, monitor.now?.active)
    }

    // ---- orders

    private val madrid = ZoneId.of("Europe/Madrid")

    private fun made(
        id: Long,
        date: String,
        stage: DownloadStage = DownloadStage.Ready,
        source: DownloadSource = DownloadSource.YouTube,
        size: Long? = null,
    ): Download {
        val at = Instant.parse(date)
        val track = size?.let { Track("h$id", "T$id", at, null, null, null, it, "mp3", AnalysisStatus.Analyzed) }
        return Download(id, source, null, "T$id", stage, at, track = track)
    }

    private fun ids(downloads: List<Download>, order: DownloadOrder) =
        arrange(downloads, order, madrid).map { (group, inIt) -> group to inIt.map { it.jobId } }

    @Test
    fun byDayWhatIsOnItsWayGoesFirst() {
        val found = listOf(
            made(1, "2026-12-11T10:00:00Z", DownloadStage.Queued),
            made(2, "2026-12-12T10:00:00Z"),
            made(3, "2026-12-12T22:59:00Z", DownloadStage.Failed),
            made(4, "2026-12-12T23:01:00Z"), // past midnight where the user is
        )
        assertEquals(
            listOf(
                DownloadGroup.Active to listOf(1L),
                DownloadGroup.Day(LocalDate.of(2026, 12, 13)) to listOf(4L),
                DownloadGroup.Day(LocalDate.of(2026, 12, 12)) to listOf(3L, 2L),
            ),
            ids(found, DownloadOrder.Day),
        )
    }

    @Test
    fun bySourceTheNewestOfEachGoesFirst() {
        val found = listOf(
            made(1, "2026-12-11T10:00:00Z", source = DownloadSource.Soulseek),
            made(2, "2026-12-11T10:00:00Z"),
            made(3, "2026-12-12T10:00:00Z", source = DownloadSource.Soulseek),
        )
        assertEquals(
            listOf(
                DownloadGroup.From(DownloadSource.YouTube) to listOf(2L),
                DownloadGroup.From(DownloadSource.Soulseek) to listOf(3L, 1L),
            ),
            ids(found, DownloadOrder.Source),
        )
    }

    @Test
    fun bySizeTheLargestGoesFirstAndTheUnknownLast() {
        val found = listOf(
            made(1, "2026-12-13T10:00:00Z", DownloadStage.Downloading),
            made(2, "2026-12-11T10:00:00Z", size = 9_000_000),
            made(3, "2026-12-12T10:00:00Z", size = 40_000_000),
        )
        assertEquals(listOf(DownloadGroup.All to listOf(3L, 2L, 1L)), ids(found, DownloadOrder.Size))
    }

    @Test
    fun byStageTheUnfinishedGoBeforeTheAnalyzed() {
        // Those waiting for a Soulseek user have a tab of their own.
        val found = (DownloadStage.entries - DownloadStage.Waiting).map { made(it.ordinal.toLong(), "2026-12-12T10:00:00Z", it) }
        assertEquals(
            listOf(
                DownloadGroup.Active to listOf(DownloadStage.Queued, DownloadStage.Downloading),
                DownloadGroup.Failed to listOf(DownloadStage.Failed),
                DownloadGroup.NotAnalyzed to listOf(DownloadStage.Analyzing, DownloadStage.AnalysisFailed),
                DownloadGroup.Analyzed to listOf(DownloadStage.Ready),
            ),
            arrange(found.reversed(), DownloadOrder.Stage, madrid).map { (group, inIt) -> group to inIt.map { it.stage }.sorted() },
        )
    }

    // ---- following

    @Test
    fun theyAreFollowedWhileTheyMoveAndNotAfter() = runTest(main.dispatcher) {
        val vm = viewModel()
        downloads.list = listOf(download("a", DownloadStage.Queued))
        val following = follow(vm)
        for (stage in listOf(DownloadStage.Downloading, DownloadStage.Analyzing, DownloadStage.Ready)) {
            downloads.list = listOf(download("a", stage))
            advanceTimeBy(DownloadsViewModel.POLL_EVERY)
            runCurrent()
            assertEquals(stage, vm.state.value.downloads!!.single().stage)
        }
        val looks = downloads.looks
        advanceTimeBy(DownloadsViewModel.POLL_EVERY * 100)
        assertEquals("nothing left to follow", looks, downloads.looks)

        downloads.list = listOf(download("a", DownloadStage.Queued))
        vm.onRefresh()
        runCurrent()
        assertEquals(looks + 1, downloads.looks)
        following.cancel() // the screen went out of sight
        advanceTimeBy(DownloadsViewModel.POLL_EVERY * 10)
        assertEquals(looks + 1, downloads.looks)
    }

    @Test
    fun theWholeHistoryIsReadOnlyAtTheStartAndAtTheEnd() = runTest(main.dispatcher) {
        val old = (1..150).map { download("old$it", DownloadStage.Ready) }
        downloads.list = listOf(download("a", DownloadStage.Downloading)) + old
        val vm = viewModel()
        follow(vm)
        advanceTimeBy(DownloadsViewModel.POLL_EVERY)
        runCurrent()
        assertEquals(listOf(Downloads.ALL, Downloads.RECENT), downloads.limits)
        assertEquals("the old ones stay", 151, vm.state.value.downloads!!.size)

        downloads.list = listOf(download("a", DownloadStage.Ready)) + old
        advanceTimeBy(DownloadsViewModel.POLL_EVERY)
        runCurrent()
        assertEquals(listOf(Downloads.ALL, Downloads.RECENT, Downloads.RECENT, Downloads.ALL), downloads.limits)
        assertEquals(151, vm.state.value.downloads!!.size)
    }

    @Test
    fun offlineKeepsTheListAndRecoversAlone() = runTest(main.dispatcher) {
        downloads.list = listOf(download("a", DownloadStage.Downloading))
        val vm = viewModel()
        follow(vm)
        downloads.failure = Outcome.Failure(AppError.Network)
        advanceTimeBy(DownloadsViewModel.POLL_EVERY)
        runCurrent()
        assertEquals(AppError.Network, vm.state.value.error)
        assertEquals(1, vm.state.value.downloads!!.size)

        downloads.failure = null
        advanceTimeBy(DownloadsViewModel.RETRY_EVERY)
        runCurrent()
        assertNull(vm.state.value.error)
    }

    @Test
    fun aRetryIsSeenAtOnce() = runTest(main.dispatcher) {
        val failed = download("a", DownloadStage.Failed)
        downloads.list = listOf(failed)
        val vm = viewModel()
        follow(vm)
        downloads.list = listOf(download("b", DownloadStage.Queued))
        vm.onRetry(failed)
        runCurrent()
        assertEquals(listOf(failed.jobId), downloads.retried)
        assertEquals("instead of the failed one", downloads.list, vm.state.value.downloads)
    }

    @Test
    fun uploadsFromThePhoneAreThereToo() = runTest(main.dispatcher) {
        val vm = viewModel()
        uploads.uploads.value = listOf(FileUpload(1, "a.mp3", FileUpload.State.Done))
        runCurrent()
        assertEquals(1, vm.state.value.uploads.size)
        vm.onClearUploads()
        runCurrent()
        assertEquals(0, vm.state.value.uploads.size)
    }
}
