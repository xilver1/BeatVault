package com.beatvault.core.session

import com.beatvault.core.testAead
import com.beatvault.core.testSessionStore
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.beatvault.core.testScope

class EncryptedSessionStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private val token = "f".repeat(64)
    private val session = StoredSession(
        server = "https://192.168.0.200.nip.io",
        username = "dj",
        token = token,
        userId = "3c0e9a4e-1b7f-4a63-9c39-6a2b1f2d7e10",
        expiresAt = "2027-01-10T18:30:00Z",
    )

    @Test
    fun roundTripAndNothingInClearOnDisk() = runBlocking {
        val file = tmp.newFile("session.pb").also { it.delete() }
        val aead = testAead()
        val scope = testScope()
        testSessionStore(file, aead, scope).updateData { session }
        scope.cancel()

        val raw = file.readBytes().decodeToString(throwOnInvalidSequence = false)
        assertFalse("token stored in clear", token in raw)
        assertFalse("username stored in clear", "\"dj\"" in raw)

        // A fresh store with the same key reads it back.
        val reread = testSessionStore(file, aead).data.first()
        assertEquals(session, reread)
    }

    @Test
    fun tamperedCiphertextReadsAsNoSession() = runBlocking {
        val file = tmp.newFile("session.pb").also { it.delete() }
        val aead = testAead()
        val scope = testScope()
        testSessionStore(file, aead, scope).updateData { session }
        scope.cancel()

        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)

        assertNull(testSessionStore(file, aead).data.first())
    }

    @Test
    fun otherKeyCannotRead() = runBlocking {
        val file = tmp.newFile("session.pb").also { it.delete() }
        val scope = testScope()
        testSessionStore(file, testAead(), scope).updateData { session }
        scope.cancel()
        // Simulates a backup restored on another device: its Keystore key differs.
        assertNull(testSessionStore(file, testAead()).data.first())
    }

    @Test
    fun missingFileIsNoSession() = runBlocking {
        val file = tmp.root.resolve("absent.pb")
        assertNull(testSessionStore(file).data.first())
    }
}
