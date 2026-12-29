package com.beatvault.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import javax.net.ssl.SSLException

private val errorJson = Json { ignoreUnknownKeys = true }

@kotlinx.serialization.Serializable
private data class ErrorBody(val error: String? = null)

/** Runs an API call and maps every failure mode to an [AppError]. */
suspend fun <T> apiCall(block: suspend () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    Outcome.Failure(httpError(e.code(), e.response()?.errorBody()?.string()))
} catch (e: SSLException) {
    Outcome.Failure(AppError.Tls)
} catch (e: IOException) {
    Outcome.Failure(AppError.Network)
} catch (e: SerializationException) {
    Outcome.Failure(AppError.Protocol)
} catch (e: IllegalArgumentException) {
    // kotlinx.serialization reports missing fields as IllegalArgumentException subclasses.
    Outcome.Failure(AppError.Protocol)
}

/** Maps an HTTP status plus the server's `{"error": "..."}` body (design §6.1). */
fun httpError(code: Int, body: String?): AppError {
    val message = body?.let {
        runCatching { errorJson.decodeFromString(ErrorBody.serializer(), it).error }.getOrNull()
    }
    return when (code) {
        400 -> AppError.BadRequest(message ?: "bad request")
        401 -> AppError.Unauthorized
        404 -> AppError.NotFound
        409 -> AppError.Conflict(message ?: "conflict")
        412 -> AppError.YouTubeSignIn
        428 -> AppError.SoundCloudSignIn
        // Without a message it isn't the gateway who speaks, but the proxy when there is no gateway.
        503 -> if (message != null) AppError.NotSetUp else AppError.Server(code, null)
        else -> AppError.Server(code, message)
    }
}
