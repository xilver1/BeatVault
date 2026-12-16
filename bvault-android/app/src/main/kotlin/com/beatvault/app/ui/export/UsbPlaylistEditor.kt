package com.beatvault.app.ui.export

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.beatvault.app.R
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.components.BvSearchField
import com.beatvault.app.ui.theme.BvTheme

object EditorTags {
    const val NAME = "editor_name"
    const val MEMBER = "editor_member"
    const val CANDIDATE = "editor_candidate"
}

/**
 * A playlist of the stick edited by hand (milestone M24): whatever made it, its
 * tracks can leave, change places, and be joined by the user's or by others
 * already on the stick. Nothing is written until the export is confirmed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbPlaylistEditor(
    editing: Editing,
    catalog: List<Pick>,
    takenNames: Set<String>,
    onChange: (Editing) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val byMember = remember(catalog) { catalog.associateBy { it.member } }
    var query by rememberSaveable { mutableStateOf("") }
    val name = editing.name.trim()
    val nameProblem = when {
        !editing.isNew -> null
        name.isEmpty() -> R.string.editor_name_needed
        name in takenNames -> R.string.editor_name_taken
        else -> null
    }
    val inPlaylist = editing.members.toSet()
    val candidates = remember(catalog, inPlaylist, query) {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        catalog.filter { pick ->
            pick.member !in inPlaylist && words.all { pick.title.orEmpty().lowercase().contains(it) }
        }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (editing.isNew) stringResource(R.string.editor_new_title) else editing.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { BvIconButton(R.drawable.ic_close, stringResource(R.string.action_cancel), onCancel) },
                    actions = {
                        TextButton(onClick = onDone, enabled = nameProblem == null) { Text(stringResource(R.string.editor_done)) }
                    },
                )
            },
        ) { padding ->
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                if (editing.isNew) {
                    item {
                        OutlinedTextField(
                            value = editing.name,
                            onValueChange = { onChange(editing.copy(name = it)) },
                            label = { Text(stringResource(R.string.editor_name)) },
                            singleLine = true,
                            isError = nameProblem != null && editing.name.isNotEmpty(),
                            supportingText = nameProblem?.takeIf { editing.name.isNotEmpty() }?.let { { Text(stringResource(it)) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s)
                                .testTag(EditorTags.NAME),
                        )
                    }
                }
                item {
                    Heading(
                        stringResource(R.string.editor_in_playlist),
                        pluralStringResource(R.plurals.track_count, editing.members.size, editing.members.size),
                    )
                }
                if (editing.members.isEmpty()) {
                    item { Note(stringResource(R.string.editor_empty)) }
                }
                itemsIndexed(editing.members, key = { _, member -> "in:$member" }) { index, member ->
                    val title = byMember[member].label()
                    fun move(to: Int) = onChange(
                        editing.copy(members = editing.members.toMutableList().apply { add(to, removeAt(index)) }),
                    )
                    TrackLine(title, byMember[member]?.onUsb == true, Modifier.testTag(EditorTags.MEMBER)) {
                        Arrow(up = true, stringResource(R.string.editor_move_up, title), enabled = index > 0) { move(index - 1) }
                        Arrow(up = false, stringResource(R.string.editor_move_down, title), enabled = index < editing.members.lastIndex) {
                            move(index + 1)
                        }
                        BvIconButton(R.drawable.ic_delete, stringResource(R.string.editor_remove, title)) {
                            onChange(editing.copy(members = editing.members - member))
                        }
                    }
                }
                item { Heading(stringResource(R.string.editor_add)) }
                item {
                    BvSearchField(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = stringResource(R.string.editor_search),
                        modifier = Modifier.padding(horizontal = BvTheme.spacing.l),
                    )
                }
                if (candidates.isEmpty()) item { Note(stringResource(R.string.editor_nothing_found)) }
                items(candidates, key = { "out:" + it.member }) { pick ->
                    val title = pick.label()
                    TrackLine(title, pick.onUsb, Modifier.testTag(EditorTags.CANDIDATE)) {
                        BvIconButton(R.drawable.ic_add, stringResource(R.string.editor_add_this, title)) {
                            onChange(editing.copy(members = editing.members + pick.member))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pick?.label(): String = this?.title ?: stringResource(R.string.editor_unknown_track)

@Composable
private fun TrackLine(title: String, onUsb: Boolean, modifier: Modifier, buttons: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(start = BvTheme.spacing.l, end = BvTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (onUsb) R.string.editor_from_usb else R.string.editor_from_library),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        buttons()
    }
}

@Composable
private fun Arrow(up: Boolean, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = label, modifier = Modifier.rotate(if (up) 180f else 0f))
    }

@Composable
private fun Heading(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        if (detail != null) Text(detail, style = BvTheme.type.numericSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
)
