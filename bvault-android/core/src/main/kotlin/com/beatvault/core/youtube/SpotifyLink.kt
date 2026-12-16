package com.beatvault.core.youtube

/*
 * Spotify only says which recordings, and in what order; the audio comes from
 * YouTube, where the server finds each one and checks it against Spotify's preview.
 */

private val spotifyPlaylist =
    Regex("""(?:open\.spotify\.com/(?:intl-[a-z]{2}/)?(?:embed/)?playlist/|spotify:playlist:)([A-Za-z0-9]{22})""")
private val spotifyTrackId = Regex("[A-Za-z0-9]{22}")
private const val TRACK_PAGE = "https://open.spotify.com/track/"

/** Prefix of a [Video.id] that is a Spotify track, which can't be mistaken for a YouTube id. */
private const val SPOTIFY = "spotify:"

/** The Spotify playlist in [text], which may be what the Spotify app shared, as one link. */
fun findSpotifyPlaylist(text: String): String? =
    spotifyPlaylist.find(text)?.let { "https://open.spotify.com/playlist/${it.groupValues[1]}" }

fun spotifyVideoId(trackId: String) = SPOTIFY + trackId

/** Is this a Spotify track rather than a YouTube video? It has no YouTube thumbnail. */
fun isSpotify(videoId: String) = videoId.startsWith(SPOTIFY)

/** The page of a Spotify track, which is how the server names its download. */
fun spotifyTrackUrl(videoId: String) = TRACK_PAGE + videoId.removePrefix(SPOTIFY)

/** The [Video.id] of the track whose page is [url]. */
internal fun spotifyIdOf(url: String): String? =
    url.removePrefix(TRACK_PAGE).takeIf { it != url && spotifyTrackId.matches(it) }?.let(::spotifyVideoId)
