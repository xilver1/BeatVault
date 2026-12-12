package com.beatvault.app.ui.welcome

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.ui.common.message
import androidx.compose.ui.unit.dp
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.server.ServerUrl
import com.beatvault.core.server.ServerUrl.ParseError

object WelcomeTags {
    const val SERVER_FIELD = "welcome.server"
    const val CONTINUE = "welcome.continue"
}

@Composable
fun WelcomeRoute(
    onServerConfirmed: (ServerUrl) -> Unit,
    viewModel: WelcomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.confirmed) {
        state.confirmed?.let {
            onServerConfirmed(it)
            viewModel.onConfirmationHandled()
        }
    }
    WelcomeScreen(
        state = state,
        onServerInputChange = viewModel::onServerInputChange,
        onContinue = viewModel::onContinue,
    )
}

@Composable
fun WelcomeScreen(
    state: WelcomeUiState,
    onServerInputChange: (String) -> Unit,
    onContinue: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(BvTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
        ) {
            Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.welcome_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.serverInput,
                onValueChange = onServerInputChange,
                label = { Text(stringResource(R.string.welcome_server_label)) },
                singleLine = true,
                isError = state.error != null,
                supportingText = state.error?.let { { Text(stringResource(it.messageRes())) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onContinue() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WelcomeTags.SERVER_FIELD),
            )
            state.connectionError?.let {
                Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = onContinue,
                enabled = !state.checking,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BvTheme.spacing.touchTargetLarge)
                    .testTag(WelcomeTags.CONTINUE),
            ) {
                if (state.checking) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Text(stringResource(R.string.welcome_continue))
                }
            }
        }
    }
}

@StringRes
fun ParseError.messageRes(): Int = when (this) {
    ParseError.Empty -> R.string.server_error_empty
    ParseError.Malformed -> R.string.server_error_malformed
    ParseError.NotHttps -> R.string.server_error_not_https
    ParseError.MissingHost -> R.string.server_error_missing_host
    ParseError.HasPath -> R.string.server_error_has_path
    ParseError.HasQueryOrFragment -> R.string.server_error_query
    ParseError.HasCredentials -> R.string.server_error_credentials
}

@Preview
@Composable
private fun WelcomePreview() {
    BvTheme { WelcomeScreen(WelcomeUiState(error = ParseError.NotHttps), {}, {}) }
}
