package com.beatvault.core.session

import androidx.datastore.core.DataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single owner of the session. Keeps an in-memory copy so the OkHttp
 * interceptor can read the token without touching disk, and persists every
 * change through the encrypted [DataStore].
 */
class SessionManager(
    private val store: DataStore<StoredSession?>,
    private val scope: CoroutineScope,
) {
    private val _session = MutableStateFlow<StoredSession?>(null)
    val session: StateFlow<StoredSession?> = _session.asStateFlow()

    private val _expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits when the server rejects the current token (the UI goes to login). */
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    private val loadLock = Mutex()
    private var loaded = false

    /** Reads the persisted session once. Call before deciding the start screen. */
    suspend fun load(): StoredSession? = loadLock.withLock {
        if (!loaded) {
            _session.value = store.data.first()
            loaded = true
        }
        _session.value
    }

    fun currentToken(): String? = _session.value?.token

    suspend fun save(session: StoredSession?) {
        store.updateData { session }
        _session.value = session
    }

    /** Called from the network layer; only clears if the rejected token is still current. */
    fun onUnauthorized(rejectedToken: String) {
        val current = _session.value ?: return
        if (current.token != rejectedToken) return
        val loggedOut = current.loggedOut()
        _session.value = loggedOut
        _expired.tryEmit(Unit)
        scope.launch { store.updateData { loggedOut } }
    }
}
