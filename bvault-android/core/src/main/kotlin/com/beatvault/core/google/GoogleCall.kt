package com.beatvault.core.google

import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException
import java.io.IOException

/** Like the server's `apiCall`, but its failures are never taken for the server's. */
internal suspend fun <T> googleCall(block: suspend () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    Outcome.Failure(AppError.Google(e.code(), detail(e.response()?.errorBody()?.string())))
} catch (e: IOException) {
    Outcome.Failure(AppError.GoogleUnreachable(e.javaClass.simpleName))
} catch (e: IllegalArgumentException) { // also what doesn't parse
    Outcome.Failure(AppError.Google(200, e.javaClass.simpleName))
}

/** Signing in fails with `{"error": "code"}`, and YouTube with `{"error": {"message": "…"}}`. */
private fun detail(body: String?): String = try {
    when (val error = Json.parseToJsonElement(body.orEmpty()).jsonObject["error"]) {
        is JsonPrimitive -> error.contentOrNull
        is JsonObject -> (error["message"] as? JsonPrimitive)?.contentOrNull
        else -> null
    }
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}.orEmpty()
