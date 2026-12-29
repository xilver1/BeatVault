package com.beatvault.app.ui.account

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.beatvault.app.R
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.common.UiMessageEffect
import com.beatvault.app.ui.components.BvErrorState
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvLoading
import com.beatvault.app.ui.ongoing.BvFloating
import com.beatvault.app.ui.ongoing.belowFloating
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.auth.Device
import com.beatvault.core.auth.Devices
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/** [devices] is null until they arrive. */
data class DevicesUiState(val devices: List<Device>? = null, val error: AppError? = null)

@HiltViewModel
class DevicesViewModel @Inject constructor(private val devices: Devices) : ViewModel() {
    private val _state = MutableStateFlow(DevicesUiState())
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = DevicesUiState()
        viewModelScope.launch {
            _state.value = when (val result = devices.list()) {
                is Outcome.Success -> DevicesUiState(result.value)
                is Outcome.Failure -> DevicesUiState(error = result.error)
            }
        }
    }

    fun onSignOut(device: Device) {
        viewModelScope.launch {
            val result = devices.signOut(device.id)
            // Not found: it signed out by itself meanwhile, which is just as well.
            if (result is Outcome.Failure && result.error != AppError.NotFound) {
                _message.value = UiMessage.Failed(result.error)
            } else {
                _state.update { it.copy(devices = it.devices?.minus(device)) }
                _message.value = UiMessage.SignedOut(device.name)
            }
        }
    }

    fun onMessageShown() { _message.value = null }
}

@Composable
fun DevicesRoute(onBack: () -> Unit, bottomBar: @Composable () -> Unit, viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    UiMessageEffect(message, snackbar, viewModel::onMessageShown)
    DevicesScreen(state, onBack, viewModel::load, viewModel::onSignOut, snackbar, bottomBar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    state: DevicesUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSignOut: (Device) -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
) {
    var asking by remember { mutableStateOf<Device?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.devices_title)) },
                navigationIcon = { BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack) },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { BvFloating() },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                state.error != null -> BvErrorState(state.error, onRetry)
                state.devices == null -> BvLoading()
                else -> LazyColumn(contentPadding = belowFloating()) {
                    items(state.devices, key = { it.id }) { DeviceRow(it, onSignOut = { asking = it }) }
                }
            }
        }
    }
    asking?.let { device ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(R.string.device_sign_out_title, device.name ?: stringResource(R.string.device_unnamed))) },
            text = { Text(stringResource(R.string.device_sign_out_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = null
                        onSignOut(device)
                    },
                ) { Text(stringResource(R.string.account_logout), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun DeviceRow(device: Device, onSignOut: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(device.name ?: stringResource(R.string.device_unnamed), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (device.current) {
                    stringResource(R.string.device_current)
                } else {
                    DateUtils.getRelativeTimeSpanString(device.lastSeen.toEpochMilli()).toString()
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (device.current) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Leaving this one is "log out", in the account menu.
        if (!device.current) TextButton(onClick = onSignOut) { Text(stringResource(R.string.account_logout)) }
    }
}

@Preview
@Composable
private fun DevicesPreview() {
    val devices = listOf(Device("1", "Google Pixel 8", Instant.EPOCH, true), Device("2", null, Instant.EPOCH, false))
    BvTheme { DevicesScreen(DevicesUiState(devices), {}, {}, {}) }
}
