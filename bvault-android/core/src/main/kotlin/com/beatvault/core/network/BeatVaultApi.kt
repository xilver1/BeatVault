package com.beatvault.core.network

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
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
    @GET("tracks")
    suspend fun tracks(@Query("limit") limit: Int, @Query("offset") offset: Int): List<TrackDto>

    @GET("tracks/{hash}/waveform")
    suspend fun waveform(@Path("hash") hash: String): WaveformDto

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

    /** The user's own playlists on YouTube. 412 unless YouTube recognises them. */
    @GET("ytdlp/my-playlists")
    suspend fun myYouTubePlaylists(): List<YouTubePlaylistSummaryDto>

    @POST("ingest/ytdlp/batch")
    suspend fun startDownloads(@Body request: BatchRequestDto): BatchResultDto

    @POST("ingest/ytdlp")
    suspend fun startDownload(@Body request: DownloadRequestDto): DownloadAcceptedDto

    @GET("ingest/ytdlp")
    suspend fun downloads(@Query("limit") limit: Int): List<DownloadDto>

    /** URLs downloaded successfully, ever. */
    @GET("ingest/ytdlp/completed")
    suspend fun completedDownloads(): List<String>

    @GET("playlists/{id}/hashes")
    suspend fun playlistHashes(@Path("id") id: String): List<String>

    @POST("exports")
    suspend fun createExport(@Body export: CreateExportDto): ExportAcceptedDto

    @GET("exports/{id}")
    suspend fun exportStatus(@Path("id") id: String): ExportStatusDto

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
