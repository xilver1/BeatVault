package com.beatvault.core.network

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** Retrofit surface of the gateway. Paths are relative to the server base URL. */
interface BeatVaultApi {
    /** Any 2xx is healthy. */
    @GET("health")
    suspend fun health(): ResponseBody

    @POST("auth/login")
    suspend fun login(@Body credentials: CredentialsDto): SessionDto

    @POST("auth/logout")
    suspend fun logout(): retrofit2.Response<Unit>

    @GET("auth/sessions")
    suspend fun devices(): List<DeviceDto>

    @DELETE("auth/sessions/{id}")
    suspend fun signOutDevice(@Path("id") id: String)

    @GET("auth/youtube/status")
    suspend fun youTubeStatus(): YouTubeStatusDto

    @POST("auth/youtube/cookies")
    suspend fun setYouTubeCookies(@Body cookies: YouTubeCookiesDto): retrofit2.Response<Unit>

    @DELETE("auth/youtube/cookies")
    suspend fun deleteYouTubeCookies()

    /** The user's library, newest first. */
    @GET("auth/soundcloud")
    suspend fun soundCloudStatus(): SoundCloudStatusDto

    @PUT("auth/soundcloud")
    suspend fun setSoundCloudSession(@Body session: SoundCloudSessionDto): retrofit2.Response<Unit>

    @DELETE("auth/soundcloud")
    suspend fun deleteSoundCloudSession()

    @GET("soundcloud/likes")
    suspend fun soundCloudLikes(@Query("next") next: String?): SoundCloudTracksDto

    @GET("soundcloud/playlists")
    suspend fun soundCloudPlaylists(): List<SoundCloudPlaylistSummaryDto>

    @GET("soundcloud/playlist")
    suspend fun soundCloudPlaylist(@Query("url") url: String): SoundCloudPlaylistDto

    @GET("soundcloud/search")
    suspend fun searchSoundCloud(@Query("q") query: String, @Query("next") next: String?): SoundCloudTracksDto

    @GET("tracks")
    suspend fun tracks(@Query("limit") limit: Int, @Query("offset") offset: Int): List<TrackDto>

    /** Those of [hashes] in the user's library. */
    @POST("tracks/lookup")
    suspend fun lookupTracks(@Body hashes: LookupDto): List<TrackDto>

    /** Two bytes for each column. */
    @GET("tracks/{hash}/waveform/detail")
    suspend fun waveform(@Path("hash") hash: String): ResponseBody

    @GET("tracks/{hash}/marks")
    suspend fun marks(@Path("hash") hash: String): MarksDto

    /** 409 if the version isn't the last one any more. */
    @PUT("tracks/{hash}/marks")
    suspend fun saveMarks(@Path("hash") hash: String, @Body change: MarksChangeDto): MarksSavedDto

    @GET("playlists")
    suspend fun playlists(): List<PlaylistDto>

    @POST("playlists")
    suspend fun createOrExtendPlaylist(@Body playlist: CreatePlaylistDto): CreatedIdDto

    @PATCH("playlists/{id}")
    suspend fun renamePlaylist(@Path("id") id: String, @Body patch: RenamePlaylistDto): PlaylistDto

    @DELETE("playlists/{id}")
    suspend fun deletePlaylist(@Path("id") id: String)

    @GET("playlists/{id}/tracks")
    suspend fun playlistTracks(@Path("id") id: String): List<TrackDto>

    @POST("playlists/{id}/remove")
    suspend fun removePlaylistTracks(@Path("id") id: String, @Body tracks: RemoveTracksDto)

    @GET("search")
    suspend fun searchYouTube(@Query("q") query: String, @Query("limit") limit: Int): List<SearchResultDto>

    @GET("ytdlp/playlist")
    suspend fun youTubePlaylist(@Query("url") url: String): YouTubePlaylistDto

    @GET("spotify/playlist")
    suspend fun spotifyPlaylist(@Query("url") url: String): SpotifyPlaylistDto

    @POST("ingest/ytdlp/batch")
    suspend fun startDownloads(@Body request: BatchRequestDto): BatchResultDto

    /** From any source. */
    @GET("downloads")
    suspend fun downloads(@Query("limit") limit: Int): List<DownloadDto>

    @POST("downloads/{id}/retry")
    suspend fun retryDownload(@Path("id") jobId: Long): DownloadAcceptedDto

    /** Only one that hasn't started, such as one waiting for a Soulseek user. */
    @POST("downloads/{id}/cancel")
    suspend fun cancelDownload(@Path("id") jobId: Long)

    @POST("imports")
    suspend fun startImport(@Body request: StartImportDto): ImportIdDto

    @GET("imports")
    suspend fun imports(): List<ImportSummaryDto>

    @GET("imports/{id}")
    suspend fun import(@Path("id") id: String): ImportViewDto

    @GET("imports/{id}/tracks/{position}")
    suspend fun importOptions(@Path("id") id: String, @Path("position") position: Int): TrackOptionsDto

    @POST("imports/{id}/plan")
    suspend fun importPlan(@Path("id") id: String, @Body plan: PlanDto): PlanAcceptedDto

    @Multipart
    @POST("ingest/upload")
    suspend fun upload(@Part title: MultipartBody.Part, @Part file: MultipartBody.Part): UploadedDto

    @GET("soulseek/searches")
    suspend fun soulseekSearches(): List<SoulseekSummaryDto>

    @POST("soulseek/searches")
    suspend fun startSoulseekSearch(@Body request: SoulseekRequestDto): SearchIdDto

    @GET("soulseek/searches/{id}")
    suspend fun soulseekSearch(@Path("id") id: Long): SoulseekSearchDto

    @POST("soulseek/searches/{id}/downloads")
    suspend fun downloadFromSoulseek(@Path("id") id: Long, @Body request: SoulseekDownloadDto): SoulseekQueuedDto

    /** URLs downloaded successfully, ever. */
    @GET("ingest/ytdlp/completed")
    suspend fun completedDownloads(): List<String>

    @GET("playlists/{id}/hashes")
    suspend fun playlistHashes(@Path("id") id: String): List<String>

    @POST("exports")
    suspend fun createExport(@Body export: CreateExportDto): ExportAcceptedDto

    @GET("exports/{id}")
    suspend fun exportStatus(@Path("id") id: String): ExportStatusDto

    /** The track's own file, as it was uploaded or downloaded. */
    @Streaming
    @GET("tracks/{hash}/raw")
    suspend fun trackFile(@Path("hash") hash: String): ResponseBody

    /** [path] as the manifest gives it, slashes included. */
    @Streaming
    @GET("exports/{id}/files/{path}")
    suspend fun exportFile(@Path("id") id: String, @Path("path", encoded = true) path: String): ResponseBody

    @DELETE("exports/{id}")
    suspend fun deleteExport(@Path("id") id: String)

    /** What the `export.pdb` of a stick contains. */
    @POST("exports/inspect")
    suspend fun inspectUsb(@Body pdb: RequestBody): InspectionDto
}
