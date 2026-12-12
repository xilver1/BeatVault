package com.beatvault.core.youtube

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.YouTubeCookiesDto
import com.beatvault.core.network.map

/**
 * The user's YouTube account, lent to the server as cookies: it can then read their
 * private playlists, and YouTube trusts its downloads. They are kept encrypted there,
 * and never come back.
 */
interface YouTubeAccount {
    enum class Status { Connected, Expired, Missing }

    suspend fun status(): Outcome<Status>

    /** [cookiesTxt] as made by [cookiesOfBrowser] or [cookiesOfFile]. */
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
