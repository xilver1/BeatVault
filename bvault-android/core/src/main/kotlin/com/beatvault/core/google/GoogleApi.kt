package com.beatvault.core.google

import com.beatvault.core.network.ApiProvider
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

/** https://developers.google.com/identity/protocols/oauth2/native-app */
internal interface GoogleOAuthApi {
    @FormUrlEncoded
    @POST("token")
    suspend fun exchange(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("code") code: String,
        @Field("code_verifier") verifier: String,
        @Field("redirect_uri") redirectUri: String,
        @Field("grant_type") grantType: String = "authorization_code",
    ): TokenDto

    @FormUrlEncoded
    @POST("token")
    suspend fun refresh(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("refresh_token") refreshToken: String,
        @Field("grant_type") grantType: String = "refresh_token",
    ): TokenDto

    @FormUrlEncoded
    @POST("revoke")
    suspend fun revoke(@Field("token") token: String): Response<Unit>
}

@Serializable
internal data class TokenDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String = "",
)

/** https://developers.google.com/youtube/v3/docs: the same calls as the CLI. */
internal interface YouTubeDataApi {
    @GET("youtube/v3/playlists?part=snippet,contentDetails&mine=true&maxResults=50")
    suspend fun myPlaylists(@Header("Authorization") auth: String, @Query("pageToken") page: String?): PageDto<PlaylistDto>

    @GET("youtube/v3/playlists?part=snippet,contentDetails")
    suspend fun playlist(@Header("Authorization") auth: String, @Query("id") id: String): PageDto<PlaylistDto>

    @GET("youtube/v3/playlistItems?part=contentDetails&maxResults=50")
    suspend fun items(
        @Header("Authorization") auth: String,
        @Query("playlistId") playlistId: String,
        @Query("pageToken") page: String?,
    ): PageDto<PlaylistItemDto>

    /** Leaves out the deleted ones, and the private ones of other people. */
    @GET("youtube/v3/videos?part=snippet,contentDetails&maxResults=50")
    suspend fun videos(@Header("Authorization") auth: String, @Query("id") ids: String): PageDto<VideoDto>
}

@Serializable
internal data class PageDto<T>(val items: List<T> = emptyList(), val nextPageToken: String? = null)

@Serializable
internal data class SnippetDto(val title: String, val channelTitle: String? = null)

@Serializable
internal data class PlaylistDto(val id: String, val snippet: SnippetDto, val contentDetails: Details) {
    @Serializable
    internal data class Details(val itemCount: Int? = null)
}

@Serializable
internal data class PlaylistItemDto(val contentDetails: Details) {
    @Serializable
    internal data class Details(val videoId: String)
}

@Serializable
internal data class VideoDto(val id: String, val snippet: SnippetDto, val contentDetails: Details) {
    /** [duration] is ISO 8601, and zero for live streams. */
    @Serializable
    internal data class Details(val duration: String? = null)
}

/** Where Google is; only tests have it anywhere else. */
class GoogleEndpoints(
    val consent: HttpUrl = "https://accounts.google.com/o/oauth2/v2/auth".toHttpUrl(),
    val oauth: HttpUrl = "https://oauth2.googleapis.com/".toHttpUrl(),
    val youTube: HttpUrl = "https://www.googleapis.com/".toHttpUrl(),
)

/** [client] must not be the server's: that one adds the BeatVault session to every request. */
internal inline fun <reified T> googleApi(base: HttpUrl, client: OkHttpClient): T = Retrofit.Builder()
    .baseUrl(base)
    .client(client)
    .addConverterFactory(ApiProvider.defaultJson.asConverterFactory("application/json".toMediaType()))
    .build()
    .create(T::class.java)
