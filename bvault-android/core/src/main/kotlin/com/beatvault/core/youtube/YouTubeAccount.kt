package com.beatvault.core.youtube

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.YouTubeCookiesDto
import com.beatvault.core.network.map

/**
 * A YouTube session lent to the server as cookies, for when YouTube doubts its
 * downloads or a video is private. They are kept encrypted there, and never come back.
 * Reading playlists doesn't need it: see [com.beatvault.core.google.GoogleAccount].
 */
interface YouTubeAccount {
    enum class Status { Connected, Expired, Missing }

    suspend fun status(): Outcome<Status>

    /** [cookiesTxt] as made by [cookiesOfFile]. */
    suspend fun connect(cookiesTxt: String): Outcome<Unit>
    suspend fun disconnect(): Outcome<Unit>
}

class ServerYouTubeAccount(private val api: SessionApi) : YouTubeAccount {
    override suspend fun status(): Outcome<YouTubeAccount.Status> = api.call { youTubeStatus() }.map {
        when (it.status) {
            "ok" -> YouTubeAccount.Status.Connected
            "expired" -> YouTubeAccount.Status.Expired
            else -> YouTubeAccount.Status.Missing
        }
    }

    override suspend fun connect(cookiesTxt: String): Outcome<Unit> =
        api.call {
            val response = setYouTubeCookies(YouTubeCookiesDto(cookiesTxt))
            if (!response.isSuccessful) throw retrofit2.HttpException(response)
        }

    override suspend fun disconnect(): Outcome<Unit> = api.call { deleteYouTubeCookies() }
}
