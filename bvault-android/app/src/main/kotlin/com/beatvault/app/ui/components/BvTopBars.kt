package com.beatvault.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R

/** An icon-only button; the label is what TalkBack reads. */
@Composable
fun BvIconButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(painterResource(icon), contentDescription = label) }
}

/** Replaces the top bar while tracks are selected. Back leaves the selection, not the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BvSelectionBar(count: Int, onClear: () -> Unit, actions: @Composable () -> Unit) {
    BackHandler(onBack = onClear)
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.selected_count, count, count)) },
        navigationIcon = { BvIconButton(R.drawable.ic_close, stringResource(R.string.action_clear_selection), onClear) },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

enum class BvTab(val label: Int, @param:DrawableRes val icon: Int) {
    Library(R.string.library_title, R.drawable.ic_library_music),
    Playlists(R.string.playlists_title, R.drawable.ic_queue_music),
    Add(R.string.add_title, R.drawable.ic_add),
    Downloads(R.string.downloads_title, R.drawable.ic_download),
}

@Composable
fun BvBottomBar(current: BvTab, onSelect: (BvTab) -> Unit) {
    NavigationBar {
        BvTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { if (tab != current) onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
                // Where you are is the app's own blue; pink is for what marks things apart.
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        }
    }
}
