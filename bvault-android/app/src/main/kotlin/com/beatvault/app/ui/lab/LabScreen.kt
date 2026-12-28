package com.beatvault.app.ui.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beatvault.app.R
import com.beatvault.app.lab.LabLog
import com.beatvault.app.lab.Tone
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.app.ui.theme.BvTheme

/** What the screen can ask of the laboratory. */
data class LabActions(
    val onMark: () -> Unit = {},
    val onStep: (String, String) -> Unit = { _, _ -> },
    val onPlay: (Boolean) -> Unit = {},
    val onOutput: (Int?) -> Unit = {},
    val onTone: (Tone) -> Unit = {},
    val onTestClick: () -> Unit = {},
    val onClearClicks: () -> Unit = {},
    val onLights: () -> Unit = {},
    val onAskPositions: () -> Unit = {},
    val onClearMidi: () -> Unit = {},
)

@Composable
fun LabRoute(onBack: () -> Unit, viewModel: LabViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Tests last minutes with nobody touching the phone.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LabScreen(
        state,
        onBack,
        LabActions(
            onMark = viewModel::onMark,
            onStep = viewModel::onStep,
            onPlay = viewModel::onPlay,
            onOutput = viewModel::onOutput,
            onTone = viewModel::onTone,
            onTestClick = viewModel::onTestClick,
            onClearClicks = viewModel::onClearClicks,
            onLights = viewModel::onLights,
            onAskPositions = viewModel::onAskPositions,
            onClearMidi = viewModel::onClearMidi,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabScreen(state: LabUiState, onBack: () -> Unit, actions: LabActions = LabActions()) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lab_title)) },
                navigationIcon = { BvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(BvTheme.spacing.l),
            verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.l),
        ) {
            item { Header(state, actions) }
            item { Steps(state, actions) }
            item { PowerSection(state) }
            item { UsbSection(state) }
            item { MidiSection(state, actions) }
            item { SoundSection(state, actions) }
            item { Title(stringResource(R.string.lab_log)) }
            items(state.log.asReversed()) { line ->
                Text(LabLog.format(line), style = BvTheme.type.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Mono(text: String) {
    Text(text, style = BvTheme.type.mono)
}

@Composable
private fun Header(state: LabUiState, actions: LabActions) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
        Note(stringResource(R.string.lab_intro))
        val time = formatDuration(state.seconds.toDouble())
        Mono(stringResource(R.string.lab_session, time, state.file ?: "—"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.m)) {
            Button(onClick = actions.onMark) { Text(stringResource(R.string.lab_mark)) }
            Note(stringResource(R.string.lab_marks, state.marks))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Steps(state: LabUiState, actions: LabActions) {
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    val names = stringArrayResource(R.array.lab_experiments)
    val steps = stringArrayResource(
        when (chosen) {
            0 -> R.array.lab_steps_e1
            1 -> R.array.lab_steps_e2
            2 -> R.array.lab_steps_e3
            else -> R.array.lab_steps_e4
        },
    )
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
        Title(stringResource(R.string.lab_steps))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            names.forEachIndexed { i, name ->
                FilterChip(selected = chosen == i, onClick = { chosen = i }, label = { Text(name) })
            }
        }
        steps.forEachIndexed { i, step ->
            val key = "E${chosen + 1}.${i + 1}"
            val done = key in state.done
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${i + 1}. $step",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = { actions.onStep(key, step) }) { Text(stringResource(R.string.lab_step_done)) }
            }
        }
    }
}

@Composable
private fun PowerSection(state: LabUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        HorizontalDivider()
        Title(stringResource(R.string.lab_power))
        val p = state.power ?: return@Column
        Mono(
            stringResource(
                R.string.lab_power_line,
                p.percent,
                stringResource(if (p.charging) R.string.lab_charging else R.string.lab_not_charging),
                p.plug,
            ),
        )
        val volts = p.millivolts / 1000.0
        Mono(
            if (p.milliamps >= 0) {
                stringResource(R.string.lab_current_in, p.milliamps, volts)
            } else {
                stringResource(R.string.lab_current_out, -p.milliamps, volts)
            },
        )
        Mono(stringResource(R.string.lab_heat, p.celsius, p.thermal) + (p.headroom?.let { " · margen %.2f".format(it) } ?: ""))
    }
}

@Composable
private fun UsbSection(state: LabUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        HorizontalDivider()
        Title(stringResource(R.string.lab_usb))
        if (state.usb.isEmpty()) Note(stringResource(R.string.lab_usb_none))
        state.usb.forEach { Mono(it.label) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MidiSection(state: LabUiState, actions: LabActions) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        HorizontalDivider()
        Title(stringResource(R.string.lab_midi))
        when {
            !state.midiAvailable -> Note(stringResource(R.string.lab_midi_missing))
            state.midiDevices.isEmpty() -> Note(stringResource(R.string.lab_midi_none))
            else -> state.midiDevices.forEach { Mono(it) }
        }
        Mono(stringResource(R.string.lab_midi_rate, state.midiPerSecond, state.midiTotal))
        state.lastMidi?.let { Mono(stringResource(R.string.lab_midi_last, it)) }
        state.controls.forEach { c ->
            Mono(stringResource(R.string.lab_midi_control, c.key, c.lastValue, c.count, c.meanGapMs, c.minGapMs, c.maxGapMs))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            OutlinedButton(onClick = actions.onLights) { Text(stringResource(R.string.lab_lights)) }
            OutlinedButton(onClick = actions.onAskPositions) { Text(stringResource(R.string.lab_positions)) }
            TextButton(onClick = actions.onClearMidi) { Text(stringResource(R.string.lab_reset)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundSection(state: LabUiState, actions: LabActions) {
    Column(verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        HorizontalDivider()
        Title(stringResource(R.string.lab_sound))
        FilterChip(
            selected = state.output == null,
            onClick = { actions.onOutput(null) },
            label = { Text(stringResource(R.string.lab_output_android)) },
        )
        state.outputs.forEach { output ->
            FilterChip(
                selected = state.output == output.id,
                onClick = { actions.onOutput(output.id) },
                label = { Text(output.label, style = BvTheme.type.mono) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val audio = state.audio
        Row(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            Button(onClick = { actions.onPlay(audio == null) }) {
                Text(stringResource(if (audio == null) R.string.lab_play else R.string.lab_stop))
            }
            if (audio != null) OutlinedButton(onClick = actions.onTestClick) { Text(stringResource(R.string.lab_test_click)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BvTheme.spacing.s)) {
            listOf(
                Tone.Silence to R.string.lab_tone_silence,
                Tone.Left to R.string.lab_tone_left,
                Tone.Right to R.string.lab_tone_right,
                Tone.Both to R.string.lab_tone_both,
            ).forEach { (tone, label) ->
                FilterChip(selected = state.tone == tone, onClick = { actions.onTone(tone) }, label = { Text(stringResource(label)) })
            }
        }
        if (audio != null) {
            Mono(
                stringResource(
                    R.string.lab_audio_line,
                    audio.rate,
                    audio.burst,
                    audio.bufferFrames,
                    audio.bufferMs,
                    stringResource(if (audio.lowLatency) R.string.lab_low_latency else R.string.lab_normal_latency),
                ),
            )
            audio.routedTo?.let { Mono(stringResource(R.string.lab_routed, it)) }
            Mono(stringResource(R.string.lab_underruns, audio.underruns))
            val clicks = audio.clicks
            if (clicks == null) {
                Note(stringResource(R.string.lab_clicks_none))
            } else {
                Mono(stringResource(R.string.lab_clicks, clicks.count, clicks.mean, clicks.min, clicks.max))
                TextButton(onClick = actions.onClearClicks) { Text(stringResource(R.string.lab_reset)) }
            }
        }
    }
}
