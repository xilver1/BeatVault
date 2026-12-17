package com.beatvault.core.downloads

import com.beatvault.core.downloads.DownloadMonitor.End
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.upload.FileUpload
import java.io.File
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Milestone M22: counting the downloads on their way, for the whole app and its notification. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadMonitorTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = object : Downloads {
        var list = emptyList<Download>()
        var failure: AppError? = null
        val limits = mutableListOf<Int>()

        override suspend fun recent(limit: Int): Outcome<List<Download>> {
            limits += limit
            return failure?.let { Outcome.Failure(it) } ?: Outcome.Success(list.take(limit))
        }

        override suspend fun retry(jobId: Long) = Outcome.Success(Unit)
        override suspend fun cancel(jobId: Long) = Outcome.Success(Unit)
    }

    private val file by lazy { File(folder.root, "counted") }
    private val uploads = MutableStateFlow(emptyList<FileUpload>())

    private fun TestScope.monitor() = DownloadMonitor(server, uploads, FileCountedDownloads(file), testTimeSource)

    private fun job(id: Long, stage: DownloadStage, title: String = "T$id") =
        Download(id, DownloadSource.YouTube, null, title, stage, Instant.EPOCH)

    private suspend fun DownloadMonitor.after(vararg jobs: Download): Transfers? {
        server.list = jobs.toList()
        look()
        check()
        return now
    }

    @Test
    fun countsFromTheFirstToTheLast() = runTest {
        val monitor = monitor()
        val old = job(1, DownloadStage.Ready)
        assertNull("what had already ended isn't news", monitor.after(old))
        assertEquals(Transfers(2, 0, 0, "T3"), monitor.after(job(2, DownloadStage.Queued), job(3, DownloadStage.Downloading), old))
        // One more is asked for meanwhile.
        assertEquals(
            Transfers(2, 1, 0, "T2"),
            monitor.after(job(2, DownloadStage.Downloading), job(4, DownloadStage.Queued), job(3, DownloadStage.Ready), old),
        )
        val ended = arrayOf(job(4, DownloadStage.AnalysisFailed), job(2, DownloadStage.Failed), job(3, DownloadStage.Ready), old)
        assertEquals("in the library even if not analyzed", Transfers(0, 2, 1), monitor.after(*ended))
        assertEquals("until the user is told", Transfers(0, 2, 1), monitor.after(*ended))
        monitor.dismiss()
        assertNull(monitor.after(*ended))
        assertEquals("the next ones start from zero", Transfers(1), monitor.after(job(5, DownloadStage.Queued), *ended))
    }

    @Test
    fun remembersThemWithTheAppClosed() = runTest {
        monitor().after(job(1, DownloadStage.Queued), job(2, DownloadStage.Queued))
        assertEquals(Transfers(0, 1, 1), monitor().after(job(1, DownloadStage.Ready), job(2, DownloadStage.Failed)))
        assertNull("told once", monitor().after(job(1, DownloadStage.Ready), job(2, DownloadStage.Failed)))
    }

    @Test
    fun aWholePlaylistIsCountedWhole() = runTest {
        val monitor = monitor()
        val playlist = (1L..250).map { job(it, DownloadStage.Queued) }
        assertEquals(Transfers(250), monitor.after(*playlist.toTypedArray()))
        assertEquals(listOf(Downloads.RECENT, Downloads.ALL), server.limits)
        val half = playlist.drop(150) + (1L..150).map { job(it, DownloadStage.Ready) }
        assertEquals(Transfers(100, 150), monitor.after(*half.toTypedArray()))
        assertEquals(350, server.limits.last())
    }

    @Test
    fun theScreenAndTheNotificationShareTheAnswer() = runTest {
        val monitor = monitor()
        server.list = listOf(job(1, DownloadStage.Queued))
        repeat(2) { backgroundScope.launch { monitor.follow() } }
        runCurrent()
        advanceTimeBy(9_100)
        assertEquals(4, server.limits.size)
    }

    @Test
    fun withNothingOnItsWayItOnlyLooksWhenAsked() = runTest {
        val monitor = monitor()
        backgroundScope.launch { monitor.follow() }
        advanceTimeBy(60_000)
        assertEquals(1, server.limits.size)
        server.list = listOf(job(1, DownloadStage.Downloading))
        monitor.look()
        runCurrent()
        assertEquals(1, monitor.now?.active)
    }

    @Test
    fun anErrorKeepsWhatWasKnownAndEndingTheSessionForgetsIt() = runTest {
        val monitor = monitor()
        val before = monitor.after(job(1, DownloadStage.Queued))
        server.failure = AppError.Network
        assertEquals(before, monitor.after())
        server.failure = AppError.Unauthorized
        assertNull(monitor.after())
        assertTrue(!file.exists())
    }

    // ---- to the end

    @Test
    fun tellsEachChangeAndThatAllHaveEnded() = runTest {
        val monitor = monitor()
        val told = mutableListOf<Transfers>()
        server.list = listOf(job(1, DownloadStage.Downloading), job(2, DownloadStage.Downloading))
        val end = async { monitor.followToTheEnd { told += it } }
        advanceTimeBy(10_000)
        server.list = listOf(job(1, DownloadStage.Downloading), job(2, DownloadStage.Ready))
        advanceTimeBy(4_000)
        server.list = listOf(job(1, DownloadStage.Ready), job(2, DownloadStage.Ready))
        assertEquals(End.AllEnded, end.await())
        assertEquals(listOf(0, 1), told.map { it.ended })
        assertEquals(Transfers(0, 2), monitor.now)
    }

    @Test
    fun stopsWatchingThoseThatDontMove() = runTest {
        server.list = listOf(job(1, DownloadStage.Downloading))
        assertEquals(End.Stalled, monitor().followToTheEnd {})
        assertTrue(currentTime in 600_000..610_000)
    }

    @Test
    fun uploadsCountTooAndKeepItGoing() = runTest {
        val monitor = monitor()
        val before = FileUpload(1, "old.mp3", FileUpload.State.Done)
        fun files(vararg states: FileUpload.State) =
            listOf(before) + states.mapIndexed { i, state -> FileUpload(i + 2L, "$i.mp3", state) }
        uploads.value = files(FileUpload.State.Uploading, FileUpload.State.Waiting)
        val told = mutableListOf<Transfers>()
        val end = async { monitor.followToTheEnd { told += it } }
        advanceTimeBy(20 * 60_000)
        assertTrue("an upload stops if the app does", end.isActive)
        uploads.value = files(FileUpload.State.Done, FileUpload.State.Uploading)
        advanceTimeBy(4_000)
        uploads.value = files(FileUpload.State.Done, FileUpload.State.Failed(FileUpload.Problem.Unsupported))
        assertEquals(End.AllEnded, end.await())
        assertEquals("not the one of before", listOf(Transfers(2, 0, 0, "0.mp3"), Transfers(1, 1, 0, "1.mp3")), told)
        assertEquals(Transfers(0, 1, 1), monitor.now)
        monitor.dismiss()
        assertNull(monitor.now)
    }

    @Test
    fun downloadsAndUploadsAreAddedUp() = runTest {
        val monitor = monitor()
        val seen = mutableListOf<Transfers?>()
        backgroundScope.launch { monitor.transfers.collect { seen += it } }
        runCurrent()
        monitor.after(job(1, DownloadStage.Queued))
        uploads.value = listOf(FileUpload(1, "a.mp3", FileUpload.State.Uploading))
        runCurrent()
        monitor.after(job(1, DownloadStage.Ready))
        monitor.dismiss()
        runCurrent()
        assertEquals("not while one is on its way", Transfers(1, 1, 0, "a.mp3"), seen.last())
        uploads.value = listOf(FileUpload(1, "a.mp3", FileUpload.State.Done))
        runCurrent()
        assertEquals(Transfers(0, 2), seen.last())
        monitor.dismiss()
        runCurrent()
        assertNull(seen.last())
    }
}
