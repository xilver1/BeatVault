package com.beatvault.core.session

import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

/**
 * DataStore serializer that encrypts a secret with an AEAD (AES-256-GCM).
 * In production the AEAD key is wrapped by the Android Keystore (design §5.4).
 * Undecryptable or corrupt data reads as nothing stored instead of crashing.
 * [purpose] ties the data to its file: one secret can't be passed off as another.
 */
open class EncryptedSerializer<T : Any>(
    private val aead: Aead,
    private val serializer: KSerializer<T>,
    purpose: String,
) : Serializer<T?> {
    private val associatedData = purpose.encodeToByteArray()

    override val defaultValue: T? = null

    override suspend fun readFrom(input: InputStream): T? {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return null
        return try {
            json.decodeFromString(serializer, aead.decrypt(bytes, associatedData).decodeToString())
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override suspend fun writeTo(t: T?, output: OutputStream) {
        if (t == null) return
        output.write(aead.encrypt(json.encodeToString(serializer, t).encodeToByteArray(), associatedData))
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

class EncryptedSessionSerializer(aead: Aead) :
    EncryptedSerializer<StoredSession>(aead, StoredSession.serializer(), "beatvault-session-v1")
