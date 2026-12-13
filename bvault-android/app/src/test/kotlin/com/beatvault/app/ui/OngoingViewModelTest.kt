package com.beatvault.app.ui

import com.beatvault.app.FakeDownloads
import com.beatvault.app.FakeLibraryRepository
import com.beatvault.app.FakeUploads
import com.beatvault.app.LibraryFocus
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.download
import com.beatvault.app.monitor
import com.beatvault.app.sessionManager
import com.beatvault.app.transfers.TransfersRunner
import com.beatvault.app.ui.ongoing.OngoingViewModel
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.Transfers
import com.beatvault.core.export.ExportChoice
import com.beatvault.core.export.ExportJob
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.Exports
import com.beatvault.core.session.StoredSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Milestone M22: what the app does by itself while downloads are on their way. */
@OptIn(ExperimentalCoroutinesApi::class)
class OngoingViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val exports = object : Exports {
        override val status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)
        override suspend fun contentsOf(usb: String) = error("not used")
        override suspend fun prepare(usb: String, choice: ExportChoice, onProgress: (Int, Int) -> Unit) = error("not used")
        override fun confirm(job: ExportJob) = Unit
        override suspend fun discard() = Unit
    }

    @Test
    fun followsThemOnlyWithASessionAndSaysHowTheyEndedForAWhile() = runTest(main.dispatcher) {
        val downloads = FakeDownloads()
        val library = FakeLibraryRepository()
        val sessions = sessionManager(scope = backgroundScope)
        var started = 0
        val runner = object : TransfersRunner {
            override fun start() { started++ }
        }
        val vm = OngoingViewModel(
            monitor(downloads, FakeUploads(), testTimeSource), runner, library, LibraryFocus(), sessions, exports,
        )
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.follow() }
        downloads.list = listOf(download("a", DownloadStage.Downloading), download("b", DownloadStage.Queued))
        advanceTimeBy(60_000)
        assertEquals("nothing to ask without a session", 0, downloads.looks)

        sessions.save(StoredSession("https://beatvault.test", "dj", token = "t1", userId = "u1"))
        runCurrent()
        assertEquals(2, vm.state.value.transfers?.active)
        assertEquals(1, started)
        assertEquals(0, library.refreshes)

        downloads.list = listOf(download("a", DownloadStage.Ready), download("b", DownloadStage.Queued))
        advanceTimeBy(4_000)
        assertEquals("seen in the library at once", 1, library.refreshes)

        downloads.list = listOf(download("a", DownloadStage.Ready), download("b", DownloadStage.Ready))
        advanceTimeBy(4_000)
        assertEquals(Transfers(ready = 2), vm.state.value.transfers)
        advanceTimeBy(20_000)
        assertNull(vm.state.value.transfers)
        assertEquals(2, library.refreshes)
    }
}
