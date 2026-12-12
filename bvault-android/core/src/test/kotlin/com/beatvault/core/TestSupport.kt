package com.beatvault.core

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.beatvault.core.session.EncryptedSessionSerializer
import com.beatvault.core.session.StoredSession
import com.google.crypto.tink.Aead
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.withLock
import java.io.File

/** JVM stand-in for the Keystore-backed AEAD: same algorithm, in-memory key. */
fun testAead(): Aead {
    AeadConfig.register()
    return KeysetHandle.newBuilder()
        .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
        .build()
        .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
}

fun testScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun testSessionStore(
    file: File,
    aead: Aead = testAead(),
    scope: CoroutineScope = testScope(),
): DataStore<StoredSession?> = DataStoreFactory.create(
    serializer = EncryptedSessionSerializer(aead),
    scope = scope,
    produceFile = { file },
)

/**
 * In-memory DataStore for tests that write the session more than once.
 * (On the Windows JVM, file-backed DataStore cannot rename over an existing
 * file; Android is unaffected. Single-write encryption tests use the real one.)
 */
class InMemoryDataStore<T>(initial: T) : DataStore<T> {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(initial)
    private val lock = kotlinx.coroutines.sync.Mutex()
    override val data: kotlinx.coroutines.flow.Flow<T> = state
    override suspend fun updateData(transform: suspend (t: T) -> T): T =
        lock.withLock { transform(state.value).also { state.value = it } }
}
