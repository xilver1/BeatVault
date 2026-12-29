package com.beatvault.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Token layer (visual design plan §1 and §4). Screens use BvTheme.* and Bv*
 * components only — never raw colours or dp — so the final design replaces
 * these values without touching any screen. Every value here is PROVISIONAL.
 */

/** BeatVault-specific semantic colours, on top of the Material 3 roles. */
@Immutable
data class BvColors(
    val statusAnalyzed: Color,
    val statusPending: Color,
    val statusRunning: Color,
    val statusFailed: Color,
    val usbPresent: Color,
    val usbToAdd: Color,
    val usbToUpdate: Color,
    val usbOrphan: Color,
    val connectionOk: Color,
    val connectionDegraded: Color,
    val connectionOffline: Color,
    /**
     * What dominates a stretch of the waveform: bass, voices and melody, or cymbals.
     * Measured on rekordbox's screen, so that a track is recognised in both.
     */
    val waveformLow: Color,
    val waveformMid: Color,
    val waveformHigh: Color,
    /** The beat grid: any beat, and the first of each bar. */
    val beat: Color,
    val downbeat: Color,
    /** A hot cue without a colour of its own, and what is written on any of them. */
    val cue: Color,
    val onCue: Color,
)

@Immutable
data class BvSpacing(
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    /** Minimum touch target; 56 dp in the export flow (visual design §4.3). */
    val touchTarget: Dp = 48.dp,
    val touchTargetLarge: Dp = 56.dp,
    val iconSmall: Dp = 16.dp,
    val iconLarge: Dp = 56.dp,
    /** Width of a 16:9 video thumbnail in a list. */
    val thumbnail: Dp = 96.dp,
    val waveform: Dp = 220.dp,
    /** The whole track in lines, on a narrow screen. */
    val waveformLines: Dp = 260.dp,
    /** The letter of a hot cue, on the waveform. */
    val cueFlag: Dp = 14.dp,
    /** The play button of the full player: the one hit without looking. */
    val playButton: Dp = 80.dp,
    /** The line of a small circular progress. */
    val ring: Dp = 3.dp,
)

/** Extra type styles: tabular numbers for BPM/durations/sizes, mono for hashes and paths. */
@Immutable
data class BvTypeExtras(
    val numeric: TextStyle,
    val numericSmall: TextStyle,
    val numericLarge: TextStyle,
    val numericDisplay: TextStyle,
    val mono: TextStyle,
)

/**
 * Electric blue first and pink second, over black (chosen by the user on 2026-12-29,
 * for the whole app and the DJ mode). Primary is for what acts and what is chosen:
 * buttons, selections, what plays. Secondary is for what marks and tells apart:
 * the icons of sources and playlists, section titles, what needs a look.
 */
private val Blue = Color(0xFF4D7CFF)
private val Pink = Color(0xFFFF4FA3)

private val DarkScheme = darkColorScheme(
    primary = Blue,
    onPrimary = Color(0xFF000F2E),
    primaryContainer = Color(0xFF1A2F6B),
    onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Pink,
    onSecondary = Color(0xFF3D0021),
    secondaryContainer = Color(0xFF6B1446),
    onSecondaryContainer = Color(0xFFFFD9E8),
    tertiary = Pink,
    onTertiary = Color(0xFF3D0021),
    background = Color(0xFF0B0B0E),
    onBackground = Color(0xFFE6E8EF),
    surface = Color(0xFF0B0B0E),
    onSurface = Color(0xFFE6E8EF),
    surfaceVariant = Color(0xFF2A2C33),
    onSurfaceVariant = Color(0xFFC5C8D3),
    surfaceContainerLowest = Color(0xFF07070A),
    surfaceContainerLow = Color(0xFF131419),
    surfaceContainer = Color(0xFF181A20),
    surfaceContainerHigh = Color(0xFF22242B),
    surfaceContainerHighest = Color(0xFF2C2E36),
    inverseSurface = Color(0xFFE6E8EF),
    inverseOnSurface = Color(0xFF2A2C33),
    inversePrimary = Color(0xFF2F5BD9),
    outline = Color(0xFF8E919C),
    outlineVariant = Color(0xFF444750),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val DarkBvColors = BvColors(
    statusAnalyzed = Color(0xFF7BD88F),
    statusPending = Color(0xFF9A9A9A),
    statusRunning = Color(0xFF6CB6FF),
    statusFailed = Color(0xFFFF7A70),
    usbPresent = Color(0xFF9A9A9A),
    usbToAdd = Color(0xFF7BD88F),
    usbToUpdate = Color(0xFF6CB6FF),
    usbOrphan = Color(0xFFFFC857),
    connectionOk = Color(0xFF7BD88F),
    connectionDegraded = Color(0xFFFFC857),
    connectionOffline = Color(0xFFFF7A70),
    waveformLow = Color(0xFF4C74D6),
    waveformMid = Color(0xFF00E0E0),
    waveformHigh = Color(0xFFF2F8FF),
    beat = Color(0xFF8A8A8A),
    downbeat = Color(0xFFFF1A1A),
    cue = Color(0xFF00E63C),
    onCue = Color(0xFF0A0A0B),
)

private val LocalBvColors = staticCompositionLocalOf { DarkBvColors }
private val LocalBvSpacing = staticCompositionLocalOf { BvSpacing() }
private val LocalBvTypeExtras = staticCompositionLocalOf {
    BvTypeExtras(TextStyle.Default, TextStyle.Default, TextStyle.Default, TextStyle.Default, TextStyle.Default)
}

@Composable
fun BvTheme(content: @Composable () -> Unit) {
    // Dark first and no dynamic colour (visual design V2, V4).
    val typography = Typography()
    val extras = BvTypeExtras(
        numeric = typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        numericSmall = typography.bodySmall.copy(fontFeatureSettings = "tnum"),
        numericLarge = typography.titleLarge.copy(fontFeatureSettings = "tnum"),
        numericDisplay = typography.displayMedium.copy(fontFeatureSettings = "tnum"),
        mono = typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
    )
    CompositionLocalProvider(
        LocalBvColors provides DarkBvColors,
        LocalBvSpacing provides BvSpacing(),
        LocalBvTypeExtras provides extras,
    ) {
        MaterialTheme(colorScheme = DarkScheme, typography = typography, content = content)
    }
}

/** Accessors: `BvTheme.colors.statusAnalyzed`, `BvTheme.spacing.l`, … */
object BvTheme {
    val colors: BvColors
        @Composable @ReadOnlyComposable get() = LocalBvColors.current
    val spacing: BvSpacing
        @Composable @ReadOnlyComposable get() = LocalBvSpacing.current
    val type: BvTypeExtras
        @Composable @ReadOnlyComposable get() = LocalBvTypeExtras.current
}
