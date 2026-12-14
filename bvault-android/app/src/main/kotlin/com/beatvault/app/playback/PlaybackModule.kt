package com.beatvault.app.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.beatvault.core.session.SessionManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PlaybackModule {
    /** About a hundred tracks at 320 kbps. Android may take the space back when it runs low. */
    private const val CACHE_BYTES = 1L shl 30

    @OptIn(UnstableApi::class)
    @Provides @Singleton
    fun trackAudio(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        sessions: SessionManager,
    ): TrackAudio = TrackAudio(
        client = client,
        cache = SimpleCache(
            File(context.cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
            StandaloneDatabaseProvider(context),
        ),
        server = { sessions.session.value?.serverUrl?.value?.toHttpUrl() },
    )
}

/** Separate so tests can do without the service, which Robolectric can't really bind. */
@Module
@InstallIn(SingletonComponent::class)
interface PlayerModule {
    companion object {
        /** One for each screen that uses it, as it keeps a track open. */
        @Provides
        fun scrubber(audio: TrackAudio): Scrubber = TrackScrubber(audio)
    }

    @Binds
    fun musicPlayer(player: SessionMusicPlayer): MusicPlayer

    @Binds
    fun connection(player: SessionMusicPlayer): PlayerConnection
}
