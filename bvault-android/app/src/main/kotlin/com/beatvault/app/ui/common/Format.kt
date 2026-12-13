package com.beatvault.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToLong

/** `6:12`, or `1:02:03` from an hour up. */
fun formatDuration(seconds: Double): String {
    val total = seconds.roundToLong()
    val (hours, minutes, secs) = Triple(total / 3600, total / 60 % 60, total % 60)
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, secs)
    }
}

/** One decimal at most, and only when it says something: `128`, `127,5`. */
fun formatBpm(bpm: Double, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(bpm)

/** `13 dic 2026`. */
fun formatDay(day: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)

fun formatDay(instant: Instant): String = formatDay(instant.atZone(ZoneId.systemDefault()).toLocalDate())

/** «Hoy», «Ayer» or the date, as a heading. */
@Composable
fun dayTitle(day: LocalDate): String = when (day) {
    LocalDate.now() -> stringResource(R.string.day_today)
    LocalDate.now().minusDays(1) -> stringResource(R.string.day_yesterday)
    else -> formatDay(day)
}
