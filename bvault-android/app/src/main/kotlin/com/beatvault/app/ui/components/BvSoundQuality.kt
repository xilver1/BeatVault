package com.beatvault.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.Sound
import com.beatvault.core.library.SoundQuality
import java.util.Locale

object QualityTags {
    const val LINE = "quality_line"
    const val SHEET = "quality_sheet"
}

/**
 * One line with only what was measured: what the file is, and how high its treble
 * reaches, «AAC 160 · agudos hasta 16,5 kHz, como un MP3 128». Nothing about how it
 * sounds beyond that: the cut is measured, the rest would be a guess. Tapping it
 * opens the card.
 */
@Composable
fun BvQualityLine(quality: SoundQuality, format: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val warn = quality.shortOfTreble()
    val text = summary(quality, format)
    Text(
        if (warn) "⚠ $text" else text,
        style = MaterialTheme.typography.labelMedium,
        color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .testTag(QualityTags.LINE)
            .clickable(role = Role.Button, onClick = onClick),
    )
}

/** Where LAME's MP3 at that many kbps cuts the treble, measured on its own encodes. */
private val LAME_CUTS = listOf(12_000 to 64, 15_000 to 96, 16_500 to 112, 17_300 to 128, 18_100 to 160, 19_100 to 192, 19_900 to 256, 21_001 to 320)

/** The MP3 by LAME that cuts the treble at [hz]; null above where any of them does. */
internal fun lameKbps(hz: Int): Int? = LAME_CUTS.firstOrNull { hz < it.first }?.second

/** The usual MP3 rates, to tell one step apart: encoders and VBR averages differ by that much. */
private val RATES = listOf(64, 96, 112, 128, 160, 192, 224, 256, 320)

/** Below where a 320 by LAME reaches, or through Opus: less treble than the best MP3. */
private fun SoundQuality.shortOfTreble() =
    soundsLike == Sound.Opus || cutoffHz?.let { it < 19_900 } == true

@Composable
private fun summary(quality: SoundQuality, format: String?): String {
    val file = claimLabel(quality.claims, format)
    val cut = quality.cutoffHz
    return when {
        quality.soundsLike == Sound.Unknown -> stringResource(R.string.quality_unknown)
        quality.soundsLike == Sound.Opus -> stringResource(R.string.quality_opus, file)
        cut == null -> stringResource(R.string.quality_full, file)
        else -> {
            val like = lameKbps(cut)
            val claims = quality.claims
            // An MP3 cut where its own rate cuts needs no comparison with itself.
            val asItSays = like == null || claims is Sound.Lossy && claims.codec == "mp3" &&
                RATES.indexOf(like).let { it >= 0 && it >= RATES.indexOf(claims.kbps) - 1 }
            if (asItSays) {
                stringResource(R.string.quality_cut, file, khz(cut))
            } else {
                stringResource(R.string.quality_cut_like, file, khz(cut), like!!)
            }
        }
    }
}

/** All that was measured, in words a DJ knows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BvQualitySheet(title: String, quality: SoundQuality, format: String?, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(QualityTags.SHEET),
    ) {
        QualityCard(title, quality, format)
    }
}

@Composable
private fun QualityCard(title: String, quality: SoundQuality, format: String?) {
    val lossless = quality.claims == Sound.Lossless
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.s),
    ) {
        Text(
            stringResource(R.string.quality_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleMedium)
        val warn = quality.shortOfTreble()
        Text(
            summary(quality, format),
            style = MaterialTheme.typography.headlineSmall,
            color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
        Text(
            stringResource(R.string.quality_file_says, claimLabel(quality.claims, format)),
            style = MaterialTheme.typography.bodyMedium,
        )
        val cut = quality.cutoffHz
        when {
            quality.soundsLike == Sound.Unknown -> Note(stringResource(R.string.quality_unknown_note))
            quality.soundsLike == Sound.Opus -> Note(stringResource(R.string.quality_opus_note))
            cut != null && warn -> Note(stringResource(R.string.quality_cut_note, khz(cut)))
        }
        val claims = quality.claims
        if (claims is Sound.Lossy && claims.codec == "aac" && cut != null && quality.soundsLike != Sound.Opus) {
            Note(stringResource(R.string.quality_aac_note))
        }
        HorizontalDivider()
        Fact(
            stringResource(R.string.quality_treble),
            quality.cutoffHz?.let { stringResource(R.string.quality_treble_cut, khz(it)) }
                ?: stringResource(R.string.quality_treble_full),
            note = stringResource(R.string.quality_treble_reference),
        )
        Fact(
            stringResource(R.string.quality_rate),
            quality.realSampleRate?.let {
                stringResource(R.string.quality_rate_made_at, khz(quality.sampleRate), khz(it))
            } ?: stringResource(R.string.quality_rate_value, khz(quality.sampleRate)),
            warn = quality.realSampleRate != null,
        )
        quality.bits?.let { bits ->
            Fact(
                stringResource(R.string.quality_bits),
                quality.realBits?.let { stringResource(R.string.quality_bits_padded, bits, it) } ?: bits.toString(),
                warn = quality.realBits != null,
            )
        }
        Fact(
            stringResource(R.string.quality_stereo),
            stringResource(if (quality.fakeStereo) R.string.quality_stereo_fake else R.string.quality_stereo_yes),
            warn = quality.fakeStereo,
        )
        // Only lossless samples show it: lossy decoders flatten whatever goes past 0 dB.
        if (lossless) {
            Fact(
                stringResource(R.string.quality_clipped),
                if (quality.clipped == 0) {
                    stringResource(R.string.quality_clipped_none)
                } else {
                    pluralStringResource(R.plurals.quality_clipped_some, quality.clipped, quality.clipped)
                },
                note = stringResource(R.string.quality_clipped_note).takeIf { quality.clipped > 0 },
            )
        }
    }
}

@Composable
private fun Fact(label: String, value: String, warn: Boolean = false, note: String? = null) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified,
                modifier = Modifier.padding(start = BvTheme.spacing.m),
            )
        }
        note?.let { Note(it) }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What the file says: its format, «MP3 320», «WAV». */
@Composable
private fun claimLabel(sound: Sound, format: String?): String = when (sound) {
    Sound.Lossless -> format?.uppercase() ?: stringResource(R.string.sound_lossless)
    is Sound.Lossy -> "${sound.codec.uppercase()} ${sound.kbps}"
    Sound.Opus -> "Opus"
    Sound.Unknown -> stringResource(R.string.quality_unknown_short)
}

/** 16 800 → «16,8»; 48 000 → «48». */
internal fun khz(hz: Int): String =
    if (hz % 1000 == 0) (hz / 1000).toString() else String.format(Locale.forLanguageTag("es-ES"), "%.1f", hz / 1000.0)

private val previewFake = SoundQuality(
    soundsLike = Sound.Lossy("mp3", 128),
    claims = Sound.Lossless,
    cutoffHz = 16_812,
    sampleRate = 96_000,
    realSampleRate = 44_100,
    bits = 24,
    realBits = 16,
    clipped = 37,
    reaches320 = false,
)

@Preview
@Composable
private fun QualityCardPreview() {
    BvTheme { Surface { QualityCard("Solar Drift (Extended Mix)", previewFake, "flac") } }
}
