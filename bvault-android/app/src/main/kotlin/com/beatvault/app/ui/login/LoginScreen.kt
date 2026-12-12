package com.beatvault.app.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.theme.BvTheme

object LoginTags {
    const val USERNAME = "login.username"
    const val PASSWORD = "login.password"
    const val SUBMIT = "login.submit"
}

@Composable
fun LoginRoute(
    onLoggedIn: () -> Unit,
    onChangeServer: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.loggedIn) {
        if (state.loggedIn) {
            viewModel.onLoginHandled()
            onLoggedIn()
        }
    }
    LoginScreen(
        state = state,
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onSubmit = viewModel::onSubmit,
        onChangeServer = onChangeServer,
    )
}

@Composable
fun LoginScreen(
    state: LoginUiState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onChangeServer: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.safeDrawingPadding().padding(BvTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
        ) {
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                state.server,
                style = BvTheme.type.mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = { Text(stringResource(R.string.login_username)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().testTag(LoginTags.USERNAME),
            )
            // Secure field: no copy, no autocorrect, masked; synced into the ViewModel.
            val password = rememberTextFieldState(state.password)
            LaunchedEffect(password) {
                snapshotFlow { password.text.toString() }.collect(onPasswordChange)
            }
            LaunchedEffect(state.password) {
                if (state.password.isEmpty() && password.text.isNotEmpty()) password.clearText()
            }
            OutlinedSecureTextField(
                state = password,
                label = { Text(stringResource(R.string.login_password)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { onSubmit() },
                modifier = Modifier.fillMaxWidth().testTag(LoginTags.PASSWORD),
            )
            state.error?.let {
                Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = onSubmit,
                enabled = state.canSubmit,
                modifier = Modifier.fillMaxWidth().heightIn(min = BvTheme.spacing.touchTargetLarge).testTag(LoginTags.SUBMIT),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Text(stringResource(R.string.login_submit))
                }
            }
            TextButton(onClick = onChangeServer) { Text(stringResource(R.string.login_change_server)) }
        }
    }
}

@Preview
@Composable
private fun LoginPreview() {
    BvTheme { LoginScreen(LoginUiState(server = "https://192.168.0.200.nip.io", username = "dj"), {}, {}, {}, {}) }
}
