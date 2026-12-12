package com.beatvault.core.network

import com.beatvault.core.server.ServerUrl
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * One Retrofit instance per server, all sharing the same [OkHttpClient]
 * (connection pool, TLS config and auth interceptor).
 *
 * [baseUrlFor] exists for tests: MockWebServer speaks plain HTTP, while a real
 * [ServerUrl] is always HTTPS.
 */
class ApiProvider(
    private val client: OkHttpClient,
    private val json: Json,
    private val baseUrlFor: (ServerUrl) -> HttpUrl = { (it.value + "/").toHttpUrl() },
) {
    private val cache = ConcurrentHashMap<ServerUrl, BeatVaultApi>()

    fun api(server: ServerUrl): BeatVaultApi = cache.getOrPut(server) {
        Retrofit.Builder()
            .baseUrl(baseUrlFor(server))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(BeatVaultApi::class.java)
    }

    companion object {
        val defaultJson = Json {
            ignoreUnknownKeys = true // servers may add fields (additive API, design §15.4)
            explicitNulls = false
        }
    }
}
