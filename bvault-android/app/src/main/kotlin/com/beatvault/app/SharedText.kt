package com.beatvault.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text another app shared with this one, until the Add screen takes it. It may
 * have to wait there for the user to log in.
 */
@Singleton
class SharedText @Inject constructor() {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun offer(text: String) { _pending.value = text.take(MAX_LENGTH).takeIf { it.isNotBlank() } }
    fun taken() { _pending.value = null }

    private companion object {
        /** A title and a link fit with room to spare; anyone can send us anything. */
        const val MAX_LENGTH = 1_000
    }
}
