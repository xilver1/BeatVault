package com.beatvault.app

import com.beatvault.core.network.Outcome
import com.beatvault.core.soundcloud.SoundCloud
import com.beatvault.core.soundcloud.SoundCloudPlaylist
import com.beatvault.core.soundcloud.SoundCloudTrack
import com.beatvault.core.soundcloud.TrackList
import com.beatvault.core.soundcloud.TrackPage
import com.beatvault.core.youtube.DownloadSummary

/** The server's SoundCloud, as the app's screens see it. */
class FakeSoundCloud : SoundCloud {
    var status: Outcome<SoundCloud.Status> = Outcome.Success(SoundCloud.Status.Connected)
    val tokens = mutableListOf<String>()
    var signedOut = false

    /** Pages of likes, by the `next` that brings each; the first is under null. */
    var likes: Map<String?, Outcome<TrackPage>> = mapOf(null to Outcome.Success(TrackPage(emptyList(), null)))
    val likesAsked = mutableListOf<String?>()
    var playlists: Outcome<List<SoundCloudPlaylist>> = Outcome.Success(emptyList())
    var lists: Map<String, Outcome<TrackList>> = emptyMap()
    var found: Outcome<TrackPage> = Outcome.Success(TrackPage(emptyList(), null))
    val searches = mutableListOf<Pair<String, String?>>()
    var downloaded: Set<String> = emptySet()
    val downloads = mutableListOf<Pair<List<String>, List<String>>>()

    override suspend fun status() = status

    override suspend fun signIn(token: String): Outcome<Unit> {
        tokens += token
        status = Outcome.Success(SoundCloud.Status.Connected)
        return Outcome.Success(Unit)
    }

    override suspend fun signOut(): Outcome<Unit> {
        signedOut = true
        return Outcome.Success(Unit)
    }

    override suspend fun likes(next: String?): Outcome<TrackPage> {
        likesAsked += next
        return likes.getValue(next)
    }

    override suspend fun playlists() = playlists

    override suspend fun open(url: String) = lists.getValue(url)

    override suspend fun search(query: String, next: String?): Outcome<TrackPage> {
        searches += query to next
        return found
    }

    override suspend fun downloadedUrls(): Outcome<Set<String>> = Outcome.Success(downloaded)

    override suspend fun download(tracks: List<SoundCloudTrack>, playlistIds: List<String>): Outcome<DownloadSummary> {
        downloads += tracks.map { it.url } to playlistIds
        return Outcome.Success(DownloadSummary(started = tracks.size, reused = 0, notFiled = 0))
    }
}
