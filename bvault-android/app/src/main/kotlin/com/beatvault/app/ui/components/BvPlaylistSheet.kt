package com.beatvault.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Playlist

/** Chooses a playlist, or names a new one, [suggestedName] to begin with. [onNone], if given, offers to use none. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BvPlaylistSheet(
    title: String,
    playlists: List<Playlist>,
    onChoose: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
    onNone: (() -> Unit)? = null,
    suggestedName: String = "",
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) {
        BvPlaylistNameDialog(
            title = stringResource(R.string.playlist_new),
            confirmLabel = stringResource(R.string.action_create),
            taken = playlists.map { it.name },
            onConfirm = onCreate,
            onDismiss = onDismiss,
            initial = suggestedName,
        )
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn {
            item {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
                )
            }
            if (onNone != null) {
                item {
                    BvPlaylistCard(
                        name = stringResource(R.string.playlist_none),
                        detail = null,
                        icon = R.drawable.ic_library_music,
                        onClick = onNone,
                    )
                }
            }
            item {
                BvPlaylistCard(
                    name = stringResource(R.string.playlist_new),
                    detail = null,
                    icon = R.drawable.ic_add,
                    onClick = { naming = true },
                )
            }
            items(playlists, key = { it.id }) { playlist ->
                BvPlaylistCard(playlist, onClick = { onChoose(playlist) })
            }
        }
    }
}
