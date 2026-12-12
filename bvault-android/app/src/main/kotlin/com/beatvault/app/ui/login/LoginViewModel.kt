package com.beatvault.app.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.core.auth.AuthService
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.session.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val error: AppError? = null,
    val loggedIn: Boolean = false,
) {
    val canSubmit: Boolean get() = username.isNotBlank() && password.isNotEmpty() && !loading
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: AuthService,
    private val sessions: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = sessions.load()
            _state.update { it.copy(server = stored?.server.orEmpty(), username = stored?.username.orEmpty()) }
        }
    }

    fun onUsernameChange(value: String) = _state.update { it.copy(username = value, error = null) }
    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null) }

    fun onSubmit() {
        val current = _state.value
        if (!current.canSubmit) return
        val server = sessions.session.value?.serverUrl ?: return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val result = auth.login(server, current.username, current.password)) {
                is Outcome.Success -> _state.update { it.copy(loading = false, password = "", loggedIn = true) }
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = result.error) }
            }
        }
    }

    fun onLoginHandled() = _state.update { it.copy(loggedIn = false) }
}
