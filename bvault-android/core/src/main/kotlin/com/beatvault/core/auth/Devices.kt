package com.beatvault.core.auth

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map
import java.time.Instant
import java.time.OffsetDateTime

/** Somewhere the user is signed in. */
data class Device(
    val id: String,
    /** Null for the CLI, which doesn't give one. */
    val name: String?,
    val lastSeen: Instant,
    /** This very phone. */
    val current: Boolean,
)

interface Devices {
    /** Most recently used first. */
    suspend fun list(): Outcome<List<Device>>

    /** The other device goes back to its login screen the next time it is used. */
    suspend fun signOut(id: String): Outcome<Unit>
}

class ServerDevices(private val api: SessionApi) : Devices {
    override suspend fun list(): Outcome<List<Device>> = api.call {
        devices().map { Device(it.id, it.deviceName, OffsetDateTime.parse(it.lastSeenAt).toInstant(), it.current) }
    }

    override suspend fun signOut(id: String): Outcome<Unit> = api.call { signOutDevice(id) }.map { }
}
