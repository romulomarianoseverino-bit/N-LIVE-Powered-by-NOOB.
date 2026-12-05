package com.example.network

import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.logging.HttpLoggingInterceptor
import com.example.BuildConfig
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Query

interface YouTubeApiService {

    @GET("youtube/v3/channels")
    suspend fun getMyChannel(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet",
        @Query("mine") mine: Boolean = true
    ): Response<YouTubeListResponse<ChannelItem>>

    @GET("youtube/v3/liveBroadcasts")
    suspend fun listLiveBroadcasts(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet,status,contentDetails",
        @Query("broadcastStatus") broadcastStatus: String = "all",
        @Query("maxResults") maxResults: Int = 20,
        @Query("id") broadcastId: String? = null
    ): Response<YouTubeListResponse<LiveBroadcastResource>>

    @POST("youtube/v3/liveBroadcasts")
    suspend fun insertLiveBroadcast(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet,status,contentDetails",
        @Body body: LiveBroadcastResource
    ): Response<LiveBroadcastResource>

    @PUT("youtube/v3/liveBroadcasts")
    suspend fun updateLiveBroadcast(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet,status,contentDetails",
        @Body body: LiveBroadcastResource
    ): Response<LiveBroadcastResource>

    @POST("youtube/v3/liveStreams")
    suspend fun insertLiveStream(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet,cdn,status",
        @Body body: LiveStreamResource
    ): Response<LiveStreamResource>

    @POST("youtube/v3/liveBroadcasts/bind")
    suspend fun bindBroadcastToStream(
        @Header("Authorization") bearer: String,
        @Query("id") broadcastId: String,
        @Query("part") part: String = "id,snippet,contentDetails,status",
        @Query("streamId") streamId: String
    ): Response<LiveBroadcastResource>

    @POST("youtube/v3/liveBroadcasts/transition")
    suspend fun transitionBroadcast(
        @Header("Authorization") bearer: String,
        @Query("broadcastStatus") broadcastStatus: String,
        @Query("id") broadcastId: String,
        @Query("part") part: String = "id,status"
    ): Response<LiveBroadcastResource>

    @GET("youtube/v3/liveChat/messages")
    suspend fun listLiveChatMessages(
        @Header("Authorization") bearer: String,
        @Query("liveChatId") liveChatId: String,
        @Query("part") part: String = "snippet,authorDetails",
        @Query("pageToken") pageToken: String? = null,
        @Query("maxResults") maxResults: Int = 100
    ): Response<YouTubeListResponse<LiveChatMessageItem>>

    @POST("youtube/v3/liveChat/messages")
    suspend fun insertLiveChatMessage(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet",
        @Body body: InsertLiveChatMessageRequest
    ): Response<LiveChatMessageItem>

    @GET("youtube/v3/videos")
    suspend fun getVideoDetails(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "liveStreamingDetails,statistics",
        @Query("id") videoId: String
    ): Response<YouTubeListResponse<VideoItem>>

    @Multipart
    @POST("upload/youtube/v3/videos")
    suspend fun uploadVideo(
        @Header("Authorization") bearer: String,
        @Query("part") part: String = "snippet,status",
        @Query("uploadType") uploadType: String = "multipart",
        @Part("metadata") metadata: RequestBody,
        @Part video: MultipartBody.Part
    ): Response<VideoItem>

    @POST("upload/youtube/v3/thumbnails/set")
    suspend fun setThumbnail(
        @Header("Authorization") bearer: String,
        @Query("videoId") videoId: String,
        @Body imageBody: RequestBody
    ): Response<Unit>

    companion object {
        fun create(): YouTubeApiService {
            val logging = HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
            }
            val client = OkHttpClient.Builder()
                .addInterceptor(logging)
                .build()
            val moshi = com.squareup.moshi.Moshi.Builder()
                .addLast(com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory())
                .build()
            return Retrofit.Builder()
                .baseUrl("https://www.googleapis.com/")
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(YouTubeApiService::class.java)
        }
    }
}
