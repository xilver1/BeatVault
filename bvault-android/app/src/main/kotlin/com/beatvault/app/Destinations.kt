package com.beatvault.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a notification leads. */
enum class Place { Library, Downloads, Export }

/** The place a notification asked for, until the app gets there. It may have to wait for the log in. */
@Singleton
class RequestedPlace @Inject constructor() {
    private val _pending = MutableStateFlow<Place?>(null)
    val pending: StateFlow<Place?> = _pending.asStateFlow()

    fun offer(intent: Intent) {
        // Any app can send us an intent: what isn't a place is ignored.
        val name = intent.getStringExtra(EXTRA) ?: return
        _pending.value = Place.entries.find { it.name == name }
    }

    fun taken() { _pending.value = null }

    companion object {
        private const val EXTRA = "com.beatvault.app.PLACE"

        fun open(context: Context, place: Place): PendingIntent = PendingIntent.getActivity(
            context,
            // Without a code of their own, all places would share the first one's intent.
            place.ordinal + 1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA, place.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** What another screen wants seen in the library, until the library shows it. */
@Singleton
class LibraryFocus @Inject constructor() {
    sealed interface Target {
        /** What has been added lately. */
        data object Recent : Target
        data class OneTrack(val hash: String) : Target
    }

    private val _pending = MutableStateFlow<Target?>(null)
    val pending: StateFlow<Target?> = _pending.asStateFlow()

    fun on(target: Target) { _pending.value = target }
    fun taken() { _pending.value = null }
}
