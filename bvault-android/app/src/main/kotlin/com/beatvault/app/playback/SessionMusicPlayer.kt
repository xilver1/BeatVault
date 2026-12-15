package com.beatvault.app.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.beatvault.core.di.ApplicationScope
import com.beatvault.core.library.Track
import com.beatvault.core.session.SessionManager
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Remote control of [PlaybackService]. Connected only while the app is on screen: the
 * music doesn't need it, and holding on would keep the service alive for nothing.
 * Main thread only.
 */
@Singleton
class SessionMusicPlayer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sessions: SessionManager,
    private val quickStart: QuickStart,
    @ApplicationScope scope: CoroutineScope,
) : MusicPlayer, PlayerConnection {
    private val mainThread = ContextCompat.getMainExecutor(context)
    private var connection: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val clock = PlaybackClock()
    override val positionMs: Long get() {
        val player = controller ?: return _state.value.positionMs
        if (!player.isPlaying) return player.currentPosition
        return clock.at(SystemClock.elapsedRealtimeNanos() / 1e6, player.currentPosition.toDouble()).roundToLong()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                clock.restart()
            }
            _state.value = playerState(player)
        }
    }

    init {
        // Someone else's queue must not outlive their session.
        scope.launch(Dispatchers.Main) {
            sessions.session.map { it?.token == null }.distinctUntilChanged().filter { it }.collect { controller?.clear() }
        }
    }

    override fun connect() {
        if (connection != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connecting = MediaController.Builder(context, token).buildAsync()
        connection = connecting
        connecting.addListener(
            {
                // Released meanwhile, or the service couldn't start.
                if (connection !== connecting) return@addListener
                val ready = runCatching { connecting.get() }.getOrNull() ?: return@addListener
                controller = ready
                ready.addListener(listener)
                if (sessions.session.value?.token == null) ready.clear()
                _state.value = playerState(ready)
            },
            mainThread,
        )
    }

    override fun release() {
        clock.restart()
        controller?.removeListener(listener)
        controller = null
        connection?.let(MediaController::releaseFuture)
        connection = null
    }

    override fun play(tracks: List<Track>, start: Int) {
        val (queue, index) = window(tracks, start)
        withController {
            setMediaItems(queue.map(Track::toMediaItem), index, 0)
            prepare()
            play()
        }
    }

    override fun togglePlaying() = withController { if (isPlaying) pauseWhereShown() else toggle() }

    override fun setPlaying(playing: Boolean) = withController {
        if (!playing && isPlaying) pauseWhereShown() else playWhenReady = playing
    }

    /**
     * Where the screen says, which is where the music sounded: the player would find out a
     * moment later that it was elsewhere, and the needle would move with nothing playing.
     */
    private fun MediaController.pauseWhereShown() {
        val shown = positionMs
        pause()
        seekTo(shown)
    }
    override fun quickStart(wanted: Boolean) { quickStart.wanted = wanted }
    override fun seekTo(positionMs: Long) = withController { seekTo(positionMs) }
    override fun next() = withController { seekToNext() }
    override fun previous() = withController { seekToPrevious() }
    override fun toggleShuffle() = withController { shuffleModeEnabled = !shuffleModeEnabled }
    override fun cycleRepeat() = withController {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Now or, if still connecting, as soon as it is done. */
    private fun withController(action: MediaController.() -> Unit) {
        connect()
        connection?.addListener({ controller?.action() }, mainThread)
    }

    private fun Player.clear() {
        stop()
        clearMediaItems()
    }
}

/** Pause, resume, start over once finished, or try again after an error. */
internal fun Player.toggle() {
    when {
        playerError != null -> {
            prepare()
            play()
        }
        playbackState == Player.STATE_ENDED -> {
            seekToDefaultPosition()
            play()
        }
        playWhenReady -> pause()
        else -> play()
    }
}

private const val QUEUED_BEFORE = 100
private const val QUEUED_AFTER = 400

/** The tracks around [start], and its place among them: hours of music, without handing over a library of thousands. */
internal fun <T> window(tracks: List<T>, start: Int): Pair<List<T>, Int> {
    val from = (start - QUEUED_BEFORE).coerceAtLeast(0)
    val to = (start + QUEUED_AFTER).coerceAtMost(tracks.size)
    return tracks.subList(from, to) to start - from
}

private const val BPM = "bpm"
private const val DURATION_MS = "durationMs"

internal fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(hash)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setExtras(
                Bundle().apply {
                    bpm?.let { putDouble(BPM, it) }
                    durationSecs?.let { putLong(DURATION_MS, (it * 1000).toLong()) }
                },
            )
            .build(),
    )
    .build()

/** Where to read it from doesn't travel between the controller and the service: it is put back there. */
internal fun MediaItem.withAddress(): MediaItem = buildUpon().setUri(TrackAudio.uri(mediaId)).build()

internal fun playerState(player: Player): PlayerState {
    val item = player.currentMediaItem ?: return PlayerState()
    val extras = item.mediaMetadata.extras
    return PlayerState(
        current = NowPlaying(
            hash = item.mediaId,
            title = item.mediaMetadata.title?.toString(),
            bpm = extras?.takeIf { it.containsKey(BPM) }?.getDouble(BPM),
            // As analyzed, until the player has seen for itself.
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: extras?.getLong(DURATION_MS) ?: 0,
            index = player.currentMediaItemIndex,
            queueSize = player.mediaItemCount,
        ),
        isPlaying = player.isPlaying,
        isLoading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING,
        hasNext = player.hasNextMediaItem(),
        shuffle = player.shuffleModeEnabled,
        repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> RepeatMode.All
            Player.REPEAT_MODE_ONE -> RepeatMode.One
            else -> RepeatMode.Off
        },
        problem = player.playerError?.let { problemOf(it.errorCode) },
        positionMs = player.currentPosition,
    )
}

internal fun problemOf(@PlaybackException.ErrorCode code: Int): PlaybackProblem = when (code) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    -> PlaybackProblem.Gone
    in 2000..2999 -> PlaybackProblem.Network // the rest of ERROR_CODE_IO_*
    else -> PlaybackProblem.Unplayable
}
