package com.beatvault.core.session

import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

/**
 * DataStore serializer that encrypts the session with an AEAD (AES-256-GCM).
 * In production the AEAD key is wrapped by the Android Keystore (design §5.4).
 * Undecryptable or corrupt data reads as "no session" instead of crashing.
 */
class EncryptedSessionSerializer(
    private val aead: Aead,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : Serializer<StoredSession?> {

    override val defaultValue: StoredSession? = null

    override suspend fun readFrom(input: InputStream): StoredSession? {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return null
        return try {
            val plain = aead.decrypt(bytes, ASSOCIATED_DATA)
            json.decodeFromString(StoredSession.serializer(), plain.decodeToString())
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override suspend fun writeTo(t: StoredSession?, output: OutputStream) {
        if (t == null) return
        val plain = json.encodeToString(StoredSession.serializer(), t).encodeToByteArray()
        output.write(aead.encrypt(plain, ASSOCIATED_DATA))
    }

    companion object {
        private val ASSOCIATED_DATA = "beatvault-session-v1".encodeToByteArray()
    }
}
