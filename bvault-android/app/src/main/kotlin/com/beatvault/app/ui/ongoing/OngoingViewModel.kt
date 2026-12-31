package com.beatvault.app.ui.ongoing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.LibraryFocus
import com.beatvault.app.transfers.TransfersRunner
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.Transfers
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.Exports
import com.beatvault.core.files.FileCopies
import com.beatvault.core.files.FileCopyStatus
import com.beatvault.app.files.FileCopyRunner
import com.beatvault.core.library.LibraryRepository
import com.beatvault.core.session.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What goes on by itself, whatever the screen. */
data class Ongoing(
    /** Null if there are none; once all have ended, for a moment, how they did. */
    val transfers: Transfers? = null,
    val export: ExportStatus = ExportStatus.Idle,
    /** The tracks' files being saved in a folder of the phone. */
    val files: FileCopyStatus = FileCopyStatus.Idle,
)

@HiltViewModel
class OngoingViewModel @Inject constructor(
    private val monitor: DownloadMonitor,
    private val runner: TransfersRunner,
    private val library: LibraryRepository,
    private val focus: LibraryFocus,
    private val sessions: SessionManager,
    exports: Exports,
    private val copies: FileCopies,
    private val copyRunner: FileCopyRunner,
) : ViewModel() {

    val state: StateFlow<Ongoing> = combine(monitor.transfers, exports.status, copies.status, ::Ongoing)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ongoing())

    /** Keeps it up to date until cancelled, which is when the app goes out of sight. */
    suspend fun follow() = coroutineScope {
        // Left halfway when the app was closed, if WorkManager hasn't taken it up again already.
        if (copies.status.value.let { it is FileCopyStatus.Copying || it is FileCopyStatus.Waiting }) copyRunner.start()
        launch {
            copies.status.collectLatest {
                if (it is FileCopyStatus.Done) {
                    delay(TELL_FOR)
                    copies.dismiss()
                }
            }
        }
        launch {
            sessions.session.map { it?.isAuthenticated == true }.distinctUntilChanged()
                .collectLatest { signedIn -> if (signedIn) monitor.follow() }
        }
        launch {
            monitor.transfers.collectLatest {
                if (it == null) return@collectLatest
                if (it.isActive) {
                    runner.start()
                } else {
                    delay(TELL_FOR)
                    monitor.dismiss()
                }
            }
        }
        // What arrives is seen in the library without having to refresh it.
        monitor.transfers.map { it?.ready ?: 0 }.distinctUntilChanged().conflate().collect { ready ->
            if (ready > 0) {
                library.refresh()
                delay(REFRESH_EVERY)
            }
        }
    }

    /** The user goes to see what has arrived. */
    fun onSeeRecent() {
        focus.on(LibraryFocus.Target.Recent)
        monitor.dismiss()
    }

    /** The user has seen how saving the files ended. */
    fun onFilesSeen() = copies.dismiss()

    /** The user goes to see one track. */
    fun onSeeTrack(hash: String) = focus.on(LibraryFocus.Target.OneTrack(hash))

    internal companion object {
        val TELL_FOR = 10.seconds

        /** Reading the whole library for each song of a playlist would be too much. */
        val REFRESH_EVERY = 10.seconds
    }
}
