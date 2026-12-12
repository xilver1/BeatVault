package com.beatvault.core.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Wire models against payloads shaped like bvault-app/api/openapi.yaml. */
class ApiModelsTest {
    private val json = ApiProvider.defaultJson

    @Test
    fun sessionResponseDecodes() {
        val body = """
            {"token":"${"a".repeat(64)}","user_id":"3c0e9a4e-1b7f-4a63-9c39-6a2b1f2d7e10",
             "expires_at":"2027-01-10T18:30:00.123456Z","unexpected":"ignored"}
        """.trimIndent()
        val dto = json.decodeFromString(SessionDto.serializer(), body)
        assertEquals("a".repeat(64), dto.token)
        assertEquals("3c0e9a4e-1b7f-4a63-9c39-6a2b1f2d7e10", dto.userId)
        assertEquals("2027-01-10T18:30:00.123456Z", dto.expiresAt)
    }

    @Test
    fun credentialsUseSnakeCaseAndOmitNullDeviceName() {
        assertEquals(
            """{"username":"dj","password":"secret123","device_name":"Pixel 8"}""",
            json.encodeToString(CredentialsDto.serializer(), CredentialsDto("dj", "secret123", "Pixel 8")),
        )
        val noDevice = json.encodeToString(CredentialsDto.serializer(), CredentialsDto("dj", "secret123"))
        assertFalse("device_name" in noDevice)
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingRequiredFieldFails() {
        Json.decodeFromString(SessionDto.serializer(), """{"token":"x"}""")
    }
}
