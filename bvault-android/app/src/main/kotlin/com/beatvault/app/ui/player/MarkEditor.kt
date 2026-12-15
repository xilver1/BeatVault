package com.beatvault.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.beatvault.app.R
import com.beatvault.app.ui.common.formatPosition
import com.beatvault.app.ui.common.formatTempo
import com.beatvault.app.ui.components.cueColor
import com.beatvault.app.ui.components.displayColor
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.marks.Cue
import com.beatvault.core.marks.CueColors
import com.beatvault.core.marks.Grid
import com.beatvault.core.marks.Marks
import com.beatvault.core.marks.TrackMarks
import kotlin.math.abs

/** The cue points and the beat grid of what is playing, as they are now. */
data class MarksState(
    /** Null until they are known. */
    val track: TrackMarks? = null,
    val snap: Boolean = true,
    val canUndo: Boolean = false,
)

/** What can be done with them. Times are those of the marks, in milliseconds. */
class MarksActions(
    /** Where the player is right now. */
    val position: () -> Double = { 0.0 },
    val onSeekTo: (Double) -> Unit = {},
    /** Where a finger has the waveform, null when it lets go, and whether it is the scrolling one. */
    val onScrub: (Double?, Boolean) -> Unit = { _, _ -> },
    /** The one that can be dragged is on screen. Again and again, as the music moves on. */
    val onWaveShown: () -> Unit = {},
    val onWaveVisible: (Boolean) -> Unit = {},
    /** Beats, forward or back. */
    val onJump: (Int) -> Unit = {},
    val onToggleSnap: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onCue: (slot: Int) -> Unit = {},
    val onMoveCueHere: (slot: Int) -> Unit = {},
    val onChangeCue: (slot: Int, color: Int, name: String) -> Unit = { _, _, _ -> },
    val onDeleteCue: (slot: Int) -> Unit = {},
    val onDownbeatHere: () -> Unit = {},
    val onDownbeatAlsoHere: () -> Unit = {},
    val onShiftGrid: (Double) -> Unit = {},
    val onTempo: (Double) -> Unit = {},
    val onMultiplyTempo: (Double) -> Unit = {},
    val onTapTempo: () -> Unit = {},
    val onResetGrid: () -> Unit = {},
)

/** The hot cues or the beat grid, one at a time. [columns] is how many hot cues go in a row. */
@Composable
internal fun MarkEditor(state: MarksState, actions: MarksActions, columns: Int, modifier: Modifier = Modifier) {
    var onGrid by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(!onGrid, { onGrid = false }, { Text(stringResource(R.string.marks_cues)) })
            FilterChip(onGrid, { onGrid = true }, { Text(stringResource(R.string.marks_grid)) })
            if (!onGrid) FilterChip(state.snap, actions.onToggleSnap, { Text(stringResource(R.string.marks_snap)) })
            IconButton(actions.onUndo, enabled = state.canUndo) {
                Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.marks_undo))
            }
        }
        when {
            state.track == null -> Hint(stringResource(R.string.marks_loading))
            onGrid -> GridPanel(state.track, actions)
            else -> CuePads(state.track.marks.cues, columns, actions)
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---- hot cues

@Composable
private fun CuePads(cues: List<Cue>, columns: Int, actions: MarksActions) {
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    for (row in (1..Cue.SLOTS).chunked(columns)) {
        Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
            for (slot in row) {
                CuePad(slot, cues.find { it.slot == slot }, Modifier.weight(1f), { actions.onCue(slot) }, { changing = slot })
            }
        }
    }
    // One row of them means that there is no height to spare.
    if (columns < Cue.SLOTS) Hint(stringResource(R.string.cue_hint))
    val cue = cues.find { it.slot == changing } ?: return
    CueSheet(cue, actions) { changing = null }
}

@Composable
private fun CuePad(slot: Int, cue: Cue?, modifier: Modifier, onClick: () -> Unit, onChange: () -> Unit) {
    val letter = Cue.letterOf(slot)
    val label = if (cue != null) {
        stringResource(R.string.cue_go, letter, listOf(formatPosition(cue.timeMs), cue.name).filter { it.isNotEmpty() }.joinToString(", "))
    } else {
        stringResource(R.string.cue_set, letter)
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = cue?.displayColor() ?: MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (cue != null) BvTheme.colors.onCue else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .heightIn(min = BvTheme.spacing.touchTargetLarge)
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = if (cue != null) stringResource(R.string.cue_change) else null,
                onLongClick = if (cue != null) onChange else null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Column(
            Modifier.padding(BvTheme.spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(letter.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (cue != null) {
                Text(
                    cue.name.ifEmpty { formatPosition(cue.timeMs) },
                    style = BvTheme.type.numericSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CueSheet(cue: Cue, actions: MarksActions, onDismiss: () -> Unit) {
    var name by rememberSaveable(cue.slot) { mutableStateOf(cue.name) }
    val close = {
        if (name.trim() != cue.name) actions.onChangeCue(cue.slot, cue.color, name)
        onDismiss()
    }
    // Whole at once: lying down, half of it would only be the name.
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = BvTheme.spacing.l).padding(bottom = BvTheme.spacing.l),
            verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.m),
        ) {
            Text(stringResource(R.string.cue_title, cue.letter, formatPosition(cue.timeMs)), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Cue.MAX_NAME) },
                label = { Text(stringResource(R.string.cue_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { close() }),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow {
                (listOf(0) + CueColors.keys).forEachIndexed { i, code ->
                    val label = if (code == 0) stringResource(R.string.cue_color_default) else stringResource(R.string.cue_color, i)
                    Swatch(code, label, chosen = code == cue.color) { actions.onChangeCue(cue.slot, code, name) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
                FilledTonalButton({ actions.onMoveCueHere(cue.slot) }) { Text(stringResource(R.string.cue_move)) }
                TextButton({ actions.onDeleteCue(cue.slot); onDismiss() }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun Swatch(code: Int, label: String, chosen: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(BvTheme.spacing.touchTarget)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(BvTheme.spacing.xxl).background(cueColor(code, BvTheme.colors.cue), CircleShape), Alignment.Center) {
            if (chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = BvTheme.colors.onCue)
        }
    }
}

// ---- beat grid

/** Small enough to hear no difference, and enough to cross a grid that is clearly off. */
private val SHIFTS_MS = listOf(-10, -1, 1, 10)

@Composable
private fun GridPanel(track: TrackMarks, actions: MarksActions) {
    val grid = track.grid
    var writing by rememberSaveable { mutableStateOf(false) }
    if (grid == null) Hint(stringResource(R.string.grid_none))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (grid != null) {
            FilledTonalButton(actions.onDownbeatHere) { Text(stringResource(R.string.grid_downbeat)) }
            FilledTonalButton(actions.onDownbeatAlsoHere) { Text(stringResource(R.string.grid_downbeat_also)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (ms in SHIFTS_MS) {
                    val label = stringResource(if (ms < 0) R.string.grid_earlier else R.string.grid_later, abs(ms))
                    SmallButton(if (ms < 0) "−${-ms}" else "+$ms", label) { actions.onShiftGrid(ms.toDouble()) }
                }
                Hint("ms")
            }
        }
        val shown = grid?.let { formatTempo(it.bpm) }
        val description = stringResource(R.string.grid_tempo, shown ?: "–")
        OutlinedButton({ writing = true }, Modifier.semantics { contentDescription = description }) {
            Text("${shown ?: "–"} ${stringResource(R.string.track_bpm)}", style = BvTheme.type.numeric)
        }
        if (grid != null) {
            Row {
                SmallButton("÷2", stringResource(R.string.grid_half)) { actions.onMultiplyTempo(0.5) }
                SmallButton("×2", stringResource(R.string.grid_double)) { actions.onMultiplyTempo(2.0) }
            }
        }
        OutlinedButton(actions.onTapTempo) { Text(stringResource(R.string.grid_tap)) }
        if (track.marks.grid != null && track.analyzed != null) {
            TextButton(actions.onResetGrid) { Text(stringResource(R.string.grid_reset)) }
        }
    }
    if (grid != null) Hint(stringResource(R.string.grid_hint))
    if (writing) {
        TempoDialog(grid?.bpm, { writing = false }) {
            writing = false
            actions.onTempo(it)
        }
    }
}

@Composable
private fun SmallButton(text: String, label: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.semantics { contentDescription = label }) { Text(text, style = MaterialTheme.typography.titleMedium) }

@Composable
private fun TempoDialog(current: Double?, onDismiss: () -> Unit, onConfirm: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.let { formatTempo(it) }.orEmpty()) }
    // The keyboard writes one or the other, depending on the phone.
    val tempo = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in Grid.BPM_RANGE }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.grid_tempo_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = tempo == null,
                supportingText = { Text(stringResource(R.string.grid_tempo_range)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { tempo?.let(onConfirm) }),
            )
        },
        confirmButton = {
            TextButton({ tempo?.let(onConfirm) }, enabled = tempo != null) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

internal val previewMarks = MarksState(
    TrackMarks(Marks(Grid(128.6, 0.0), listOf(Cue(1, 0.0), Cue(2, 37_330.0, 0x2A, "Drop"), Cue(5, 60_000.0, 0x09)))),
    canUndo = true,
)

@Preview(widthDp = 380)
@Preview(widthDp = 380, fontScale = 2f)
@Composable
private fun MarkEditorPreview() {
    BvTheme {
        Surface {
            Column(Modifier.padding(16.dp)) {
                MarkEditor(previewMarks, MarksActions(), columns = 4)
                GridPanel(previewMarks.track!!, MarksActions())
            }
        }
    }
}
