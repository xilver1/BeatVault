package com.beatvault.core.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyLinkTest {
    private val id = "37i9dQZF1DX6J5NfMJS675"
    private val playlist = "https://open.spotify.com/playlist/$id"

    @Test
    fun everyFormOfAPlaylistLinkIsTheSamePlaylist() {
        for (text in listOf(
            "https://open.spotify.com/playlist/$id?si=1a2b3c",
            "https://open.spotify.com/intl-es/playlist/$id",
            "open.spotify.com/embed/playlist/$id",
            "Escucha Techno en Spotify https://open.spotify.com/playlist/$id?si=x",
            "spotify:playlist:$id",
        )) {
            assertEquals(text, playlist, findSpotifyPlaylist(text))
        }
        assertNull(findSpotifyPlaylist("https://open.spotify.com/album/$id"))
        assertNull(findSpotifyPlaylist("https://www.youtube.com/playlist?list=PL1"))
    }

    @Test
    fun aTrackIsKnownByItsPageAndHasNoYouTubeThumbnail() {
        val video = spotifyVideoId("4uLU6hMCjMI75M1A2tKUQC")
        assertTrue(isSpotify(video))
        assertFalse(isSpotify("dQw4w9WgXcQ"))
        assertEquals("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", spotifyTrackUrl(video))
        assertEquals(video, spotifyIdOf(spotifyTrackUrl(video)))
        assertNull(spotifyIdOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(spotifyIdOf("https://open.spotify.com/track/short"))
    }

    @Test
    fun aSpotifyTrackIsAskedForAsWhatToFind() {
        val track = SpotifyTrack("Uno", listOf("Ana", "Bea"), 200_500, "https://p.scdn.co/mp3-preview/x")
        val request = toRequest(Video(spotifyVideoId("4uLU6hMCjMI75M1A2tKUQC"), "Ana, Bea - Uno", spotify = track))
        assertEquals("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", request.url)
        assertEquals(listOf("Ana", "Bea"), request.match?.artists)
        assertEquals(200_500L, request.match?.durationMs)
        assertNull("a video is asked for as itself", toRequest(Video("dQw4w9WgXcQ")).match)
    }
}
