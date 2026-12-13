package com.beatvault.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpErrorTest {
    @Test fun badRequestKeepsServerMessage() =
        assertEquals(AppError.BadRequest("no playlists selected"), httpError(400, """{"error":"no playlists selected"}"""))

    @Test fun unauthorizedIgnoresBody() = assertEquals(AppError.Unauthorized, httpError(401, """{"error":"unauthorized"}"""))
    @Test fun notFound() = assertEquals(AppError.NotFound, httpError(404, null))
    @Test fun conflict() = assertEquals(AppError.Conflict("username already taken"), httpError(409, """{"error":"username already taken"}"""))
    @Test fun serverErrorWithMessage() = assertEquals(AppError.Server(500, "internal error"), httpError(500, """{"error":"internal error"}"""))
    @Test fun serverErrorWithGarbageBody() = assertEquals(AppError.Server(502, null), httpError(502, "<html>bad gateway</html>"))
    @Test fun unknownFieldsIgnored() = assertEquals(AppError.Server(507, "x"), httpError(507, """{"error":"x","retry":3}"""))
}
