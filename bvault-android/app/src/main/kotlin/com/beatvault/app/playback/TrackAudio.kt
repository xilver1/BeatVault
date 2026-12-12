package com.beatvault.app.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Where the player reads a track from: what it already played, kept on the phone,
 * and otherwise the server, only the part it is missing.
 */
@OptIn(UnstableApi::class)
class TrackAudio(
    private val client: OkHttpClient,
    private val cache: Cache,
    /** Of the current session. Asked on every read, so nothing about it is kept in the queue. */
    private val server: () -> HttpUrl?,
) {
    fun dataSourceFactory(): DataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        // The hash names the content, whatever the server it came from.
        .setCacheKeyFactory { spec -> checkNotNull(spec.uri.lastPathSegment) }
        .setUpstreamDataSourceFactory(ResolvingDataSource.Factory(OkHttpDataSource.Factory(client), ::onServer))
        // A full or failing disk is no reason to stop the music.
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private fun onServer(spec: DataSpec): DataSpec {
        val base = server() ?: throw IOException("no session")
        val url = base.newBuilder()
            .addPathSegment("tracks").addPathSegment(checkNotNull(spec.uri.lastPathSegment)).addPathSegment("raw")
            .build()
        return spec.withUri(url.toString().toUri())
    }

    companion object {
        fun uri(hash: String): Uri = Uri.Builder().scheme("beatvault").authority("track").appendPath(hash).build()
    }
}
