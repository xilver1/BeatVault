package com.beatvault.app.ui.export

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.export.ExportRunner
import com.beatvault.app.export.UsbAccess
import com.beatvault.core.export.ExportChoice
import com.beatvault.core.export.ExportPreview
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.ExportStopped
import com.beatvault.core.export.Exports
import com.beatvault.core.export.ServerCopy
import com.beatvault.core.export.UsbContents
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ExportUiState {
    data object Loading : ExportUiState

    /** [wrongPlace]: something was picked, but not the root of a stick. */
    data class NoUsb(val wrongPlace: Boolean = false) : ExportUiState

    /** The stick can't be used, or what was asked can't be done. */
    data class Problem(val problem: ExportProblem) : ExportUiState

    data class Choosing(
        val usb: UsbContents,
        /** Those of the user that aren't on the stick. */
        val others: List<Playlist>,
        val choice: ExportChoice = ExportChoice(),
        /** Set while the server works on it. */
        val preparing: Preparing? = null,
    ) : ExportUiState {
        /** A library needs at least one playlist. */
        val leavesNothing: Boolean get() = choice.add.isEmpty() && choice.remove.isNotEmpty() && choice.remove.size == usb.playlists.size
    }

    data class Confirming(val preview: ExportPreview) : ExportUiState

    /** Already confirmed: copying, waiting, stopped or done. */
    data class Running(val status: ExportStatus) : ExportUiState
}

data class Preparing(val done: Int = 0, val total: Int = 0)

@HiltViewModel
class ExportViewModel @Inject constructor(
    private val exports: Exports,
    private val runner: ExportRunner,
    private val usb: UsbAccess,
    private val repository: PlaylistRepository,
) : ViewModel() {

    /** Everything but the playlists of the server, which may change at any time. */
    private data class Screen(
        val stick: String? = null,
        val wrongPlace: Boolean = false,
        val contents: UsbContents? = null,
        val problem: ExportProblem? = null,
        val choice: ExportChoice = ExportChoice(),
        val preparing: Preparing? = null,
        val preview: ExportPreview? = null,
    )

    private val screen = MutableStateFlow(Screen(stick = usb.remembered()))
    private var work: Job? = null

    val state: StateFlow<ExportUiState> = combine(screen, repository.playlists(), exports.status) { screen, playlists, status ->
        when {
            status != ExportStatus.Idle -> ExportUiState.Running(status)
            screen.problem != null -> ExportUiState.Problem(screen.problem)
            screen.stick == null -> ExportUiState.NoUsb(screen.wrongPlace)
            screen.preview != null -> ExportUiState.Confirming(screen.preview)
            screen.contents == null -> ExportUiState.Loading
            else -> {
                val onUsb = screen.contents.playlists.mapNotNullTo(HashSet()) { it.sourceId }
                ExportUiState.Choosing(screen.contents, playlists.filter { it.id !in onUsb }, screen.choice, screen.preparing)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExportUiState.Loading)

    init {
        viewModelScope.launch { repository.refresh() }
        if (exports.status.value == ExportStatus.Idle) onReadUsb()
    }

    fun pickerStart(): Uri? = usb.pickerStart()

    fun onUsbPicked(picked: Uri?) {
        if (picked == null) return
        if (usb.remember(picked)) {
            screen.value = Screen(stick = picked.toString())
            onReadUsb()
        } else {
            screen.value = Screen(wrongPlace = true)
        }
    }

    fun onReadUsb() {
        val stick = screen.value.stick ?: return
        screen.value = Screen(stick = stick)
        attempt { screen.update { it.copy(contents = exports.contentsOf(stick)) } }
    }

    /** [id] is the server's; the names below are the ones on the stick. */
    fun onAdd(id: String) = choose { it.copy(add = it.add.toggle(id)) }

    fun onUpdate(name: String) = choose { it.copy(update = it.update.toggle(name), remove = it.remove - name) }

    fun onRemove(name: String) = choose { it.copy(remove = it.remove.toggle(name), update = it.update - name) }

    fun onUpdateAll() {
        val changed = screen.value.contents?.playlists.orEmpty().filter { it.onServer is ServerCopy.Changed }.map { it.name }
        choose { it.copy(update = it.update + changed, remove = it.remove - changed.toSet()) }
    }

    private fun choose(change: (ExportChoice) -> ExportChoice) = screen.update {
        if (it.preparing != null) it else it.copy(choice = change(it.choice))
    }

    private fun Set<String>.toggle(value: String) = if (value in this) this - value else this + value

    fun onPrepare() {
        val now = screen.value
        if (now.stick == null || now.choice.size == 0 || now.preparing != null) return
        screen.update { it.copy(preparing = Preparing()) }
        attempt {
            val preview = exports.prepare(now.stick, now.choice) { done, total ->
                screen.update { it.copy(preparing = Preparing(done, total)) }
            }
            screen.update { it.copy(preview = preview, preparing = null) }
        }
    }

    /** Back from the preview, or while it is being prepared. */
    fun onBackToChoosing() {
        work?.cancel()
        screen.update { it.copy(preview = null, preparing = null) }
    }

    fun onConfirm(replaceChangedOnPlayer: Boolean, removeOrphans: Boolean) {
        val preview = screen.value.preview ?: return
        exports.confirm(preview.job.copy(overwriteChangedOutside = replaceChangedOnPlayer, removeOrphans = removeOrphans))
        runner.start()
        screen.value = Screen(stick = screen.value.stick)
    }

    fun onResume() = runner.start()

    /** Stops it for good, or closes the result. */
    fun onFinish() {
        runner.cancel()
        viewModelScope.launch {
            exports.discard()
            onReadUsb()
        }
    }

    private fun attempt(block: suspend () -> Unit) {
        work?.cancel()
        work = viewModelScope.launch {
            try {
                block()
            } catch (e: ExportStopped) {
                screen.update { it.copy(problem = e.problem, preparing = null) }
            }
        }
    }
}
