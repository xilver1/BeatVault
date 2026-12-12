package com.beatvault.app.ui.common

import java.text.NumberFormat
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
