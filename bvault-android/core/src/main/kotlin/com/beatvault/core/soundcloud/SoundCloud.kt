package com.beatvault.core.soundcloud

import com.beatvault.core.network.BatchRequestDto
import com.beatvault.core.network.BatchVideoDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.SoundCloudSessionDto
import com.beatvault.core.network.SoundCloudTrackDto
import com.beatvault.core.network.SoundCloudTracksDto
import com.beatvault.core.network.map
import com.beatvault.core.youtube.DownloadSummary

/** What downloading a track would give, as SoundCloud describes it (milestone M25). */
enum class SoundCloudQuality {
    /** The file its author uploaded: WAV, AIFF, FLAC, MP3… */
    Original,

    /** The usual stream: AAC of 160 kbps. */
    Aac160,

    /** AAC 96, MP3 128: its author uploaded a poor file. */
    Low,

    /** Encrypted: no one can download it. */
    Drm,

    /** Go+ only: 30 seconds without it. */
    Preview,

    /** Not available in this country. */
    Blocked;

    val downloadable get() = this == Original || this == Aac160 || this == Low

    companion object {
        fun of(wire: String): SoundCloudQuality = when (wire) {
            "original" -> Original
            "aac_160" -> Aac160
            "low" -> Low
            "drm" -> Drm
            "preview" -> Preview
            else -> Blocked
        }
    }
}

data class SoundCloudTrack(
    /** Its page, which is also what identifies it. */
    val url: String,
    val title: String,
    val artist: String? = null,
    val durationSecs: Double? = null,
    val artworkUrl: String? = null,
    val quality: SoundCloudQuality = SoundCloudQuality.Aac160,
    /** Where its author offers it outside SoundCloud (Hypeddit and the like). */
    val externalDownload: String? = null,
)

/** Tracks a page at a time; [next] brings the following one. */
data class TrackPage(val tracks: List<SoundCloudTrack>, val next: String?)

data class SoundCloudPlaylist(
    val title: String,
    val url: String,
    val kind: Kind,
    val trackCount: Int? = null,
    val artworkUrl: String? = null,
) {
    enum class Kind { Own, Liked, ForYou }
}

/** What a link leads to: a playlist's tracks, or one track. */
data class TrackList(val title: String, val url: String, val tracks: List<SoundCloudTrack>)

/**
 * SoundCloud with the user's own account, through the server, which keeps the
 * session encrypted and does the reading and the downloading (design §12.7).
 * Everything but [status] and [signIn] fails with
 * [com.beatvault.core.network.AppError.SoundCloudSignIn] until there is a session
 * SoundCloud accepts.
 */
interface SoundCloud {
    enum class Status { Connected, Expired, Missing }

    suspend fun status(): Outcome<Status>

    /** [token] is the `oauth_token` cookie the sign-in window ended with. */
    suspend fun signIn(token: String): Outcome<Unit>

    suspend fun signOut(): Outcome<Unit>

    suspend fun likes(next: String? = null): Outcome<TrackPage>

    suspend fun playlists(): Outcome<List<SoundCloudPlaylist>>

    /** A playlist's tracks, or the one track a link is to. */
    suspend fun open(url: String): Outcome<TrackList>

    suspend fun search(query: String, next: String? = null): Outcome<TrackPage>

    /** Pages of the tracks downloaded before. */
    suspend fun downloadedUrls(): Outcome<Set<String>>

    /** Asks for all of [tracks] at once. Those already in the library only join [playlistIds]. */
    suspend fun download(tracks: List<SoundCloudTrack>, playlistIds: List<String>): Outcome<DownloadSummary>
}

class ServerSoundCloud(private val api: SessionApi) : SoundCloud {
    override suspend fun status(): Outcome<SoundCloud.Status> = api.call { soundCloudStatus() }.map {
        when (it.status) {
            "ok" -> SoundCloud.Status.Connected
            "expired" -> SoundCloud.Status.Expired
            else -> SoundCloud.Status.Missing
        }
    }

    override suspend fun signIn(token: String): Outcome<Unit> = api.call {
        val response = setSoundCloudSession(SoundCloudSessionDto(token))
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
    }

    override suspend fun signOut(): Outcome<Unit> = api.call { deleteSoundCloudSession() }

    override suspend fun likes(next: String?): Outcome<TrackPage> =
        api.call { soundCloudLikes(next) }.map { it.toPage() }

    override suspend fun playlists(): Outcome<List<SoundCloudPlaylist>> = api.call { soundCloudPlaylists() }.map { found ->
        found.map {
            val kind = when (it.kind) {
                "own" -> SoundCloudPlaylist.Kind.Own
                "for_you" -> SoundCloudPlaylist.Kind.ForYou
                else -> SoundCloudPlaylist.Kind.Liked
            }
            SoundCloudPlaylist(it.title, it.url, kind, it.trackCount, it.artworkUrl)
        }
    }

    override suspend fun open(url: String): Outcome<TrackList> =
        api.call { soundCloudPlaylist(url) }.map { TrackList(it.title, it.url, it.tracks.toTracks()) }

    override suspend fun search(query: String, next: String?): Outcome<TrackPage> =
        api.call { searchSoundCloud(query.trim(), next) }.map { it.toPage() }

    override suspend fun downloadedUrls(): Outcome<Set<String>> =
        api.call { completedDownloads() }.map { urls -> urls.filterTo(HashSet()) { isSoundCloudTrack(it) } }

    override suspend fun download(tracks: List<SoundCloudTrack>, playlistIds: List<String>): Outcome<DownloadSummary> =
        api.call { startDownloads(BatchRequestDto(tracks.map { BatchVideoDto(it.url, it.title) }, playlistIds)) }
            .map { DownloadSummary(it.queued, it.reused, it.unknown) }
}

private fun SoundCloudTracksDto.toPage() = TrackPage(tracks.toTracks(), next)

/** Each track once, in its first place: a page may list one twice. */
private fun List<SoundCloudTrackDto>.toTracks(): List<SoundCloudTrack> = distinctBy { it.url }.map {
    SoundCloudTrack(
        url = it.url,
        title = it.title,
        artist = it.artist,
        durationSecs = it.durationSeconds,
        artworkUrl = it.artworkUrl,
        quality = SoundCloudQuality.of(it.quality),
        externalDownload = it.externalDownload,
    )
}
