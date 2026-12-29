package com.beatvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist

@Composable
fun BvPlaylistCard(playlist: Playlist, onClick: () -> Unit, modifier: Modifier = Modifier) = BvPlaylistCard(
    name = playlist.name,
    detail = pluralStringResource(R.plurals.track_count, playlist.trackCount, playlist.trackCount),
    icon = R.drawable.ic_queue_music,
    onClick = onClick,
    modifier = modifier,
)

@Composable
fun BvPlaylistCard(
    name: String,
    detail: String?,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
    ) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(Modifier.size(BvTheme.spacing.touchTarget), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            }
        }
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(
                    detail,
                    style = BvTheme.type.numericSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview
@Composable
private fun PlaylistCardPreview() {
    BvTheme { Surface { BvPlaylistCard(Playlist("1", "Techno Peak", 42), onClick = {}) } }
}
