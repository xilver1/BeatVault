package com.beatvault.app.ui.welcome

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.beatvault.core.auth.AuthService
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.server.ServerUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WelcomeUiState(
    val serverInput: String = ServerUrl.DEFAULT,
    val error: ServerUrl.ParseError? = null,
    val checking: Boolean = false,
    val connectionError: AppError? = null,
    val confirmed: ServerUrl? = null,
)

@HiltViewModel
class WelcomeViewModel @Inject constructor(
    private val auth: AuthService,
) : ViewModel() {

    private val _state = MutableStateFlow(WelcomeUiState())
    val state: StateFlow<WelcomeUiState> = _state.asStateFlow()

    fun onServerInputChange(value: String) {
        _state.update { it.copy(serverInput = value, error = null, connectionError = null) }
    }

    fun onContinue() {
        if (_state.value.checking) return
        val url = when (val result = ServerUrl.parse(_state.value.serverInput)) {
            is ServerUrl.Result.Invalid -> {
                _state.update { it.copy(error = result.error, confirmed = null) }
                return
            }
            is ServerUrl.Result.Ok -> result.url
        }
        _state.update { it.copy(checking = true, error = null, connectionError = null) }
        viewModelScope.launch {
            when (val health = auth.checkServer(url)) {
                is Outcome.Success -> {
                    auth.selectServer(url)
                    _state.update { it.copy(checking = false, confirmed = url) }
                }
                is Outcome.Failure -> _state.update { it.copy(checking = false, connectionError = health.error) }
            }
        }
    }

    fun onConfirmationHandled() {
        _state.update { it.copy(confirmed = null) }
    }
}
