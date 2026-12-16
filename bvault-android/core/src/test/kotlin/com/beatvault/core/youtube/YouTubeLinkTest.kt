package com.beatvault.core.youtube

import com.beatvault.core.downloads.DownloadProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinkTest {
    private val video = YouTubeLink.Video("dQw4w9WgXcQ")

    @Test
    fun everyFormOfAVideoLinkIsTheSameVideo() {
        for (link in listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "http://youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=42s",
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc",
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "youtu.be/dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ",
            "https://www.youtube.com/live/dQw4w9WgXcQ?feature=share",
            "  Mira esto:\nhttps://youtu.be/dQw4w9WgXcQ ",
        )) {
            assertEquals(link, video, findYouTubeLink(link))
        }
    }

    /** Asking yt-dlp for the original link would download the entire playlist. */
    @Test
    fun aVideoOpenedFromAPlaylistIsJustThatVideo() {
        val link = findYouTubeLink("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123&index=4")
        assertEquals(video, link)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", watchUrl((link as YouTubeLink.Video).id))
    }

    @Test
    fun aPlaylistOnItsOwnIsToldApart() {
        val url = "https://www.youtube.com/playlist?list=PL123"
        assertEquals(YouTubeLink.Playlist(url), findYouTubeLink("Mi set: $url"))
    }

    @Test
    fun anythingElseIsNotALink() {
        for (text in listOf(
            "", "Solar Drift extended mix", "beautifully", "https://soundcloud.com/a/b",
            "https://www.youtube.com/@canal", "https://www.youtube.com/watch?v=corto",
            "https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ",
        )) {
            assertNull(text, findYouTubeLink(text))
        }
    }

    @Test
    fun sharedTextWithoutTheLinksIsWhatToSearchFor() {
        assertEquals("Solar Drift de Nadie", withoutLinks("Solar Drift de Nadie\n https://www.shazam.com/track/1"))
    }

    @Test
    fun pastDownloadsAreRecognisedHoweverTheyWereAskedFor() {
        assertEquals("dQw4w9WgXcQ", videoIdOf("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("the CLI accepts bare ids", "dQw4w9WgXcQ", videoIdOf("dQw4w9WgXcQ"))
        assertNull(videoIdOf("https://soundcloud.com/a/b"))
    }

    @Test
    fun problemsWorthExplaining() {
        val cases = mapOf(
            "ERROR: [youtube] x: Sign in to confirm you\u2019re not a bot. Use --cookies" to DownloadProblem.SignInRequired,
            "ERROR: [youtube] x: Private video. Sign in if you've been granted access" to DownloadProblem.Private,
            "ERROR: [youtube] x: Video unavailable" to DownloadProblem.Unavailable,
            "HTTP Error 403: Forbidden" to DownloadProblem.Other,
            "Not on YouTube: no candidate is the recording Spotify has" to DownloadProblem.NotOnYouTube,
            null to DownloadProblem.Other,
        )
        for ((error, problem) in cases) assertEquals(error, problem, DownloadProblem.of(error))
    }

    @Test
    fun whereAPlaylistIsExpectedTheWholeOfItIsMeant() {
        val whole = "https://www.youtube.com/playlist?list=PL_1-a"
        assertEquals(whole, findPlaylist("Mira: https://youtu.be/aaaaaaaaaaa?list=PL_1-a&si=x"))
        assertEquals(whole, findPlaylist("music.youtube.com/playlist?list=PL_1-a"))
        assertEquals(whole, findPlaylist("https://www.youtube.com/watch?v=aaaaaaaaaaa&list=PL_1-a&index=3"))
        assertEquals("a lone video is still worth opening", watchUrl("aaaaaaaaaaa"), findPlaylist("https://youtu.be/aaaaaaaaaaa"))
        assertNull(findPlaylist("https://example.com/?list=PL_1-a"))
        assertNull(findPlaylist("techno 2026"))
    }
}
