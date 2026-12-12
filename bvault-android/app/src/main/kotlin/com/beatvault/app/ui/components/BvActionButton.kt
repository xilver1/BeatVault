package com.beatvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.beatvault.app.ui.theme.BvTheme

/** The floating button for a screen's main action. While [busy] it ignores taps. */
@Composable
fun BvActionButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    ExtendedFloatingActionButton(
        onClick = { if (!busy) onClick() },
        icon = {
            if (busy) {
                CircularProgressIndicator(Modifier.size(BvTheme.spacing.xl), color = LocalContentColor.current)
            } else {
                Icon(painterResource(icon), contentDescription = null)
            }
        },
        text = { Text(label) },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        // Material hides the text of this button from TalkBack, leaving it nameless.
        modifier = modifier.semantics { contentDescription = label },
    )
}
