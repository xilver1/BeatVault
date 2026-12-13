package com.beatvault.core.export

/** Guesses how long a copy will take from how it has gone so far. */
internal class Pace(private val nowMillis: () -> Long) {
    private var start: Pair<Long, Long>? = null

    /** Null until there is something to go by. */
    fun secondsLeft(bytesDone: Long, bytesTotal: Long): Long? {
        val now = nowMillis()
        val (since, from) = start ?: (now to bytesDone).also { start = it }
        val elapsed = now - since
        if (elapsed < SETTLE_MILLIS || bytesDone <= from) return null
        return ((bytesTotal - bytesDone).toDouble() / (bytesDone - from) * elapsed / 1_000).toLong()
    }

    private companion object {
        const val SETTLE_MILLIS = 5_000L
    }
}
