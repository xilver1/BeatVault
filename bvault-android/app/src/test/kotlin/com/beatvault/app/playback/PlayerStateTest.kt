package com.beatvault.app.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerStateTest {
    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()

    @After
    fun tearDown() = player.release()

    @Test
    fun describesTheQueue() {
        assertEquals(PlayerState(), playerState(player))

        val tracks = listOf(track("a", bpm = 121.9, durationSecs = 90.5), track("b", title = null, bpm = null, durationSecs = null))
        player.setMediaItems(tracks.map { it.toMediaItem().withAddress() })
        player.repeatMode = Player.REPEAT_MODE_ONE
        val first = playerState(player)
        assertEquals(NowPlaying("a", "Track a", 121.9, 90_500, index = 0, queueSize = 2), first.current)
        assertEquals(RepeatMode.One, first.repeat)
        assertEquals(true, first.hasNext)

        player.seekToNextMediaItem()
        val last = playerState(player)
        assertEquals(NowPlaying("b", null, null, 0, index = 1, queueSize = 2), last.current)
        assertEquals(false, last.hasNext)
        assertNull(last.problem)
    }

    /** Against a controller the error is gone as soon as prepare() is called, which once made this pause instead. */
    @Test
    fun playAfterAnErrorTriesAgain() {
        val calls = mutableListOf<String>()
        fun player(error: PlaybackException?, playWhenReady: Boolean, state: Int = Player.STATE_READY) =
            object : ForwardingPlayer(player) {
                var current = error
                override fun getPlayerError() = current
                override fun getPlayWhenReady() = playWhenReady
                override fun getPlaybackState() = state
                override fun prepare() { calls += "prepare"; current = null }
                override fun play() { calls += "play" }
                override fun pause() { calls += "pause" }
                override fun seekToDefaultPosition() { calls += "restart" }
            }
        val failed = PlaybackException("", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        player(failed, playWhenReady = true, Player.STATE_IDLE).toggle()
        assertEquals(listOf("prepare", "play"), calls)
        calls.clear()
        player(null, playWhenReady = true).toggle()
        player(null, playWhenReady = false).toggle()
        assertEquals(listOf("pause", "play"), calls)
        calls.clear()
        player(null, playWhenReady = true, Player.STATE_ENDED).toggle()
        assertEquals(listOf("restart", "play"), calls)
    }

    @Test
    fun aHugeLibraryIsQueuedAroundTheChosenTrack() {
        val library = (0..2000).toList()
        val (queue, start) = window(library, 1000)
        assertEquals(1000, queue[start])
        assertEquals(900 to 1399, queue.first() to queue.last())

        assertEquals(0 to 0, window(library, 0).let { (q, s) -> q.first() to s })
        assertEquals(2000, window(library, 2000).let { (q, s) -> q[s] })
        assertEquals(listOf(1, 2, 3) to 1, window(listOf(1, 2, 3), 1))
    }

    @Test
    fun problemsTheUserCanTellApart() {
        assertEquals(PlaybackProblem.Network, problemOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(PlaybackProblem.Network, problemOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(PlaybackProblem.Gone, problemOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(PlaybackProblem.Unplayable, problemOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertEquals(PlaybackProblem.Unplayable, problemOf(PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
