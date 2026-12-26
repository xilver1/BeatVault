package com.beatvault.app.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.beatvault.app.R
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.auth.AuthService
import com.beatvault.core.session.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AccountViewModel @Inject constructor(
    sessions: SessionManager,
    private val auth: AuthService,
) : ViewModel() {
    val session = sessions.session

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            auth.logout()
            onDone()
        }
    }
}

/** Who is signed in and where; the settings screen will take over from it. */
@Composable
fun AccountMenu(
    onOpenDevices: () -> Unit,
    onOpenYouTube: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenLab: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel(),
) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        BvIconButton(R.drawable.ic_account_circle, stringResource(R.string.account_title)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.padding(horizontal = BvTheme.spacing.m, vertical = BvTheme.spacing.s)) {
                Text(session?.username.orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text(
                    session?.server.orEmpty(),
                    style = BvTheme.type.mono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.youtube_mine)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_queue_music), contentDescription = null) },
                onClick = {
                    open = false
                    onOpenYouTube()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.devices_title)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_devices), contentDescription = null) },
                onClick = {
                    open = false
                    onOpenDevices()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.lab_title)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_usb), contentDescription = null) },
                onClick = {
                    open = false
                    onOpenLab()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.account_logout)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_logout), contentDescription = null) },
                onClick = {
                    open = false
                    viewModel.logout(onLoggedOut)
                },
            )
        }
    }
}
