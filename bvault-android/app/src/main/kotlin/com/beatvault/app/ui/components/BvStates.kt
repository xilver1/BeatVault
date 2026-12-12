package com.beatvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.beatvault.app.R
import com.beatvault.app.ui.common.message
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.network.AppError

/** Full-screen "nothing here", with what to do about it. Scrolls, so pull-to-refresh works on it. */
@Composable
fun BvEmptyState(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(BvTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(BvTheme.spacing.iconLarge),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null) Button(onClick = onAction) { Text(actionLabel) }
    }
}

/** Nothing cached and the server could not be read. */
@Composable
fun BvErrorState(error: AppError, onRetry: () -> Unit, modifier: Modifier = Modifier) = BvEmptyState(
    icon = R.drawable.ic_cloud_off,
    title = stringResource(R.string.error_title),
    body = error.message(),
    modifier = modifier,
    actionLabel = stringResource(R.string.action_retry),
    onAction = onRetry,
)

@Composable
fun BvLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** Above a list that is still usable but could not be brought up to date. */
@Composable
fun BvStaleBanner(error: AppError, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
        ) {
            Icon(
                painterResource(R.drawable.ic_cloud_off),
                contentDescription = null,
                tint = BvTheme.colors.connectionOffline,
            )
            Column {
                Text(stringResource(R.string.stale_title), style = MaterialTheme.typography.labelLarge)
                Text(
                    error.message(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview
@Composable
private fun StatesPreview() {
    BvTheme {
        Surface {
            Column {
                BvStaleBanner(AppError.Network)
                BvErrorState(AppError.Network, onRetry = {})
            }
        }
    }
}
