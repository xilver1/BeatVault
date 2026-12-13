package com.beatvault.app.ui.start

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.app.Place
import com.beatvault.app.RequestedPlace
import com.beatvault.app.SharedText
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class StartDestination { Welcome, Login, Home }

/** Decides the first screen from the persisted session, and relays what can change it later. */
@HiltViewModel
class StartViewModel @Inject constructor(
    private val sessions: SessionManager,
    private val shared: SharedText,
    private val requested: RequestedPlace,
) : ViewModel() {

    private val _start = MutableStateFlow<StartDestination?>(null)

    /** `null` while the encrypted session is being read. */
    val start: StateFlow<StartDestination?> = _start.asStateFlow()

    /**
     * False once the user logs out or the server rejects the session. A state and not an
     * event, which could come before anyone is listening: the server may well answer first.
     */
    val signedIn: Flow<Boolean> = sessions.session.map { it?.isAuthenticated == true }

    /** Text shared from another app that no screen has dealt with yet. */
    val sharedText: StateFlow<String?> = shared.pending

    fun onSharedTextTaken() = shared.taken()

    /** Where the notification the user has tapped leads. */
    val requestedPlace: StateFlow<Place?> = requested.pending

    fun onPlaceReached() = requested.taken()

    init {
        viewModelScope.launch { _start.value = destinationFor(sessions.load()) }
    }

    companion object {
        fun destinationFor(session: StoredSession?): StartDestination = when {
            session == null -> StartDestination.Welcome
            session.isAuthenticated -> StartDestination.Home
            else -> StartDestination.Login
        }
    }
}
