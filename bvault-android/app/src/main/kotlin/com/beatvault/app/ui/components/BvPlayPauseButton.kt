package com.beatvault.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme

/** Plays or pauses. While [loading] it spins, and a tap still stops it. */
@Composable
fun BvPlayPauseButton(playing: Boolean, loading: Boolean, onClick: () -> Unit, large: Boolean = false) {
    val content = @Composable {
        val label = stringResource(if (playing || loading) R.string.player_pause else R.string.player_play)
        if (loading) {
            CircularProgressIndicator(Modifier.size(BvTheme.spacing.xl), color = LocalContentColor.current)
        }
        Icon(
            painterResource(if (playing || loading) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = label,
            modifier = Modifier.size(
                when {
                    loading -> BvTheme.spacing.iconSmall
                    large -> BvTheme.spacing.touchTarget
                    else -> BvTheme.spacing.xl
                },
            ),
        )
    }
    if (large) {
        FilledIconButton(onClick, Modifier.size(BvTheme.spacing.playButton), content = content)
    } else {
        IconButton(onClick, content = content)
    }
}
