package com.beatvault.app.lab

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedWriter
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Everything the laboratory sees, with the time since the session began. It goes to logcat
 * (tag BVLab), read from the PC over wireless debugging, and to a file of its own in
 * Android/data/<app>/files/lab, in case the connection drops.
 */
@Singleton
class LabLog @Inject constructor(@ApplicationContext private val context: Context) {
    data class Line(val ms: Long, val kind: String, val text: String)

    private val _lines = MutableStateFlow<List<Line>>(emptyList())
    /** The latest lines that are not MIDI, which would drown the rest on screen. */
    val lines: StateFlow<List<Line>> = _lines.asStateFlow()

    private var startNanos = SystemClock.elapsedRealtimeNanos()
    private var writer: BufferedWriter? = null
    var file: File? = null
        private set

    @Synchronized
    fun begin() {
        end()
        startNanos = SystemClock.elapsedRealtimeNanos()
        _lines.value = emptyList()
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT))
        file = context.getExternalFilesDir("lab")?.let { File(it, "lab-$stamp.log") }
        writer = runCatching { file?.bufferedWriter() }.getOrNull()
        add("sesion", "inicio ${LocalDateTime.now()} archivo=${file?.name}")
    }

    @Synchronized
    fun end() {
        writer?.runCatching { flush(); close() }
        writer = null
    }

    /** [onScreen] false for what comes many times a second. */
    @Synchronized
    fun add(kind: String, text: String, onScreen: Boolean = true) {
        val ms = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000
        val line = Line(ms, kind, text)
        val formatted = format(line)
        Log.i(TAG, formatted)
        writer?.runCatching { write(formatted); newLine() }
        if (onScreen) _lines.value = (_lines.value + line).takeLast(SCREEN_LINES)
    }

    @Synchronized
    fun flush() { writer?.runCatching { flush() } }

    companion object {
        const val TAG = "BVLab"
        private const val SCREEN_LINES = 60

        fun format(line: Line) = "%d.%03d %s %s".format(Locale.ROOT, line.ms / 1000, line.ms % 1000, line.kind, line.text)
    }
}
