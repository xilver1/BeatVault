package com.beatvault.core.di

import android.content.Context
import android.os.Build
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import androidx.room.Room
import com.beatvault.core.BuildConfig
import com.beatvault.core.R
import com.beatvault.core.auth.AuthRepository
import com.beatvault.core.auth.AuthService
import com.beatvault.core.auth.Devices
import com.beatvault.core.auth.ServerDevices
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.downloads.FileCountedDownloads
import com.beatvault.core.downloads.ServerDownloads
import com.beatvault.core.export.Exports
import com.beatvault.core.export.FileExportJobStore
import com.beatvault.core.export.SafUsbFileSystem
import com.beatvault.core.export.UsbExports
import com.beatvault.core.files.FileCopies
import com.beatvault.core.files.SafCopyFolder
import com.beatvault.core.files.ServerTrackFiles
import com.beatvault.core.files.StoredFileCopyJobs
import com.beatvault.core.files.TrackShares
import com.beatvault.core.google.BrowserGoogleAccount
import com.beatvault.core.google.GoogleAccount
import com.beatvault.core.google.GoogleClient
import com.beatvault.core.google.GoogleGrant
import com.beatvault.core.google.GoogleYouTube
import com.beatvault.core.library.CachedLibraryRepository
import com.beatvault.core.library.CachedPlaylistRepository
import com.beatvault.core.library.LibraryCache
import com.beatvault.core.library.LibraryRepository
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.marks.FileMarksRepository
import com.beatvault.core.marks.MarksRepository
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.SessionApi
import com.beatvault.core.player.ServerWaveforms
import com.beatvault.core.player.Waveforms
import com.beatvault.core.session.EncryptedSerializer
import com.beatvault.core.session.EncryptedSessionSerializer
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import com.beatvault.core.imports.ServerSpotifyImports
import com.beatvault.core.imports.SpotifyImports
import com.beatvault.core.soulseek.ServerSoulseek
import com.beatvault.core.soulseek.Soulseek
import com.beatvault.core.upload.ContentFiles
import com.beatvault.core.upload.ServerUploads
import com.beatvault.core.upload.Uploads
import com.beatvault.core.soundcloud.ServerSoundCloud
import com.beatvault.core.soundcloud.SoundCloud
import com.beatvault.core.youtube.ServerYouTubeAccount
import com.beatvault.core.youtube.ServerYouTubeRepository
import com.beatvault.core.youtube.YouTubeAccount
import com.beatvault.core.youtube.YouTubeRepository
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    @Provides @Singleton @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton
    fun json(): Json = ApiProvider.defaultJson

    @Provides @Singleton
    fun sessionDataStore(
        @ApplicationContext context: Context,
        aead: Aead,
        @ApplicationScope scope: CoroutineScope,
    ): DataStore<StoredSession?> = DataStoreFactory.create(
        serializer = EncryptedSessionSerializer(aead),
        scope = CoroutineScope(scope.coroutineContext + Dispatchers.IO),
        produceFile = { context.dataStoreFile("session.pb") },
    )

    @Provides @Singleton
    fun sessionManager(
        store: DataStore<StoredSession?>,
        @ApplicationScope scope: CoroutineScope,
    ): SessionManager = SessionManager(store, scope)

    @Provides @Singleton
    fun okHttpClient(sessions: SessionManager): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(sessions))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides @Singleton
    fun apiProvider(client: OkHttpClient, json: Json): ApiProvider = ApiProvider(client, json)

    @Provides @Singleton
    fun authService(
        apis: ApiProvider,
        sessions: SessionManager,
        cache: LibraryCache,
        google: BrowserGoogleAccount,
        monitor: DownloadMonitor,
        marks: MarksRepository,
    ): AuthService =
        AuthRepository(
            apis = apis,
            sessions = sessions,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            cache = {
                cache.dao().clear()
                google.forget()
                monitor.clear()
                marks.clear()
            },
        )

    @Provides @Singleton
    fun sessionApi(apis: ApiProvider, sessions: SessionManager): SessionApi = SessionApi(apis, sessions)

    @Provides @Singleton
    fun libraryRepository(api: SessionApi, cache: LibraryCache): LibraryRepository =
        CachedLibraryRepository(api, cache.dao())

    @Provides @Singleton
    fun playlistRepository(api: SessionApi, cache: LibraryCache): PlaylistRepository =
        CachedPlaylistRepository(api, cache.dao())

    @Provides @Singleton
    fun youTubeRepository(api: SessionApi, google: BrowserGoogleAccount): YouTubeRepository =
        ServerYouTubeRepository(api, GoogleYouTube(google, googleClient))

    @Provides @Singleton
    fun downloads(api: SessionApi): Downloads = ServerDownloads(api)

    @Provides @Singleton
    fun downloadMonitor(@ApplicationContext context: Context, downloads: Downloads, uploads: Uploads): DownloadMonitor =
        DownloadMonitor(downloads, uploads.uploads, FileCountedDownloads(context.filesDir.resolve("counted_downloads")))

    @Provides @Singleton
    fun soulseek(api: SessionApi): Soulseek = ServerSoulseek(api)

    @Provides @Singleton
    fun soundCloud(api: SessionApi): SoundCloud = ServerSoundCloud(api)

    @Provides @Singleton
    fun spotifyImports(api: SessionApi): SpotifyImports = ServerSpotifyImports(api)

    @Provides @Singleton
    fun uploads(
        @ApplicationContext context: Context,
        api: SessionApi,
        playlists: PlaylistRepository,
        @ApplicationScope scope: CoroutineScope,
    ): Uploads = ServerUploads(api, playlists, ContentFiles(context.contentResolver), scope)

    @Provides @Singleton
    fun browserGoogleAccount(
        @ApplicationContext context: Context,
        aead: Aead,
        @ApplicationScope scope: CoroutineScope,
    ): BrowserGoogleAccount = BrowserGoogleAccount(
        client = GoogleClient(BuildConfig.GOOGLE_CLIENT_ID, BuildConfig.GOOGLE_CLIENT_SECRET).takeIf { it.id.isNotEmpty() },
        grant = DataStoreFactory.create(
            serializer = EncryptedSerializer(aead, GoogleGrant.serializer(), "beatvault-google-v1"),
            scope = CoroutineScope(scope.coroutineContext + Dispatchers.IO),
            produceFile = { context.dataStoreFile("google.pb") },
        ),
        http = googleClient,
        doneText = context.getString(R.string.google_done),
    )

    @Provides
    fun googleAccount(google: BrowserGoogleAccount): GoogleAccount = google

    /** Not the server's, which would send Google the BeatVault session. */
    private val googleClient by lazy { OkHttpClient() }

    @Provides @Singleton
    fun youTubeAccount(api: SessionApi): YouTubeAccount = ServerYouTubeAccount(api)

    @Provides @Singleton
    fun devices(api: SessionApi): Devices = ServerDevices(api)

    @Provides @Singleton
    fun waveforms(api: SessionApi): Waveforms = ServerWaveforms(api)

    @Provides @Singleton
    fun marks(@ApplicationContext context: Context, api: SessionApi, cache: LibraryCache): MarksRepository =
        FileMarksRepository(api, context.filesDir.resolve("marks"), onTempo = cache.dao()::setTempo)

    @Provides @Singleton
    fun usbExports(
        @ApplicationContext context: Context,
        api: SessionApi,
        sessions: SessionManager,
        marks: MarksRepository,
    ): UsbExports = UsbExports(
        api = api,
        marks = marks,
        sessions = sessions,
        jobs = FileExportJobStore(context.filesDir.resolve("export_job.json")),
        appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
        usbAt = { SafUsbFileSystem(context.contentResolver, it.toUri()) },
    )

    @Provides
    fun exports(exports: UsbExports): Exports = exports

    @Provides @Singleton
    fun fileCopies(@ApplicationContext context: Context, api: SessionApi): FileCopies = FileCopies(
        jobs = StoredFileCopyJobs(context.filesDir.resolve("file_copies.json")),
        files = ServerTrackFiles(api),
        folderAt = { SafCopyFolder.at(context.contentResolver, it.toUri()) },
    )

    @Provides @Singleton
    fun trackShares(@ApplicationContext context: Context, api: SessionApi): TrackShares =
        TrackShares(ServerTrackFiles(api), context.cacheDir.resolve("shared"))


    @Provides @Singleton
    fun libraryCache(@ApplicationContext context: Context): LibraryCache =
        Room.databaseBuilder(context, LibraryCache::class.java, "library_cache.db")
            // Only ever a copy of what the server has: rebuilding beats migrating.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
}

/** Separate so tests can swap the Keystore-backed key (Robolectric has no Keystore). */
@Module
@InstallIn(SingletonComponent::class)
object CryptoModule {
    /** AES-256-GCM key, itself encrypted by a non-exportable Android Keystore key. */
    @Provides @Singleton
    fun sessionAead(@ApplicationContext context: Context): Aead {
        AeadConfig.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(context, "session_keyset", "beatvault_crypto")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://beatvault_session_master_key")
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
}

