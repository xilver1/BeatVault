package com.beatvault.app.ui.common

import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncState(
    val running: Boolean = false,
    /** The user pulled to refresh, so they expect to see it happening. */
    val requestedByUser: Boolean = false,
    /** Why the last sync failed; what is on screen may be out of date. */
    val error: AppError? = null,
)

/** Runs one refresh at a time and tells the screen how it is going. */
class Syncer(private val scope: CoroutineScope, private val refresh: suspend () -> Outcome<Unit>) {

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    fun sync(byUser: Boolean = false) {
        if (_state.value.running) {
            if (byUser) _state.update { it.copy(requestedByUser = true) }
            return
        }
        // The previous error stays until this attempt ends, so a banner doesn't blink.
        _state.update { it.copy(running = true, requestedByUser = byUser) }
        scope.launch {
            val result = refresh()
            _state.value = SyncState(error = (result as? Outcome.Failure)?.error)
        }
    }
}
