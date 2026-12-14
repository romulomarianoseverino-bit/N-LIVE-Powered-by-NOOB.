package com.example.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class YouTubeListResponse<T>(
    val items: List<T> = emptyList(),
    val nextPageToken: String? = null,
    val pollingIntervalMillis: Long? = null
)

@JsonClass(generateAdapter = true)
data class ChannelItem(
    val id: String,
    val snippet: ChannelSnippet? = null
)

@JsonClass(generateAdapter = true)
data class ChannelSnippet(
    val title: String = "",
    val description: String = ""
)

@JsonClass(generateAdapter = true)
data class LiveBroadcastResource(
    val id: String? = null,
    val snippet: LiveBroadcastSnippet? = null,
    val status: LiveBroadcastStatus? = null,
    val contentDetails: LiveBroadcastContentDetails? = null
)

@JsonClass(generateAdapter = true)
data class LiveBroadcastSnippet(
    val title: String,
    val description: String? = null,
    val scheduledStartTime: String? = null,
    val actualStartTime: String? = null,
    val liveChatId: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveBroadcastStatus(
    val privacyStatus: String = "unlisted",
    val lifeCycleStatus: String? = null,
    val selfDeclaredMadeForKids: Boolean? = false
)

@JsonClass(generateAdapter = true)
data class LiveBroadcastContentDetails(
    val boundStreamId: String? = null,
    val enableAutoStart: Boolean? = true,
    val enableAutoStop: Boolean? = true,
    val enableDvr: Boolean? = true,
    val latencyPreference: String? = "normal"
)

@JsonClass(generateAdapter = true)
data class LiveStreamResource(
    val id: String? = null,
    val snippet: LiveStreamSnippet? = null,
    val cdn: LiveStreamCdn? = null,
    val status: LiveStreamStatus? = null
)

@JsonClass(generateAdapter = true)
data class LiveStreamSnippet(
    val title: String,
    val description: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveStreamCdn(
    val frameRate: String = "30fps",
    val ingestionType: String = "rtmp",
    val resolution: String = "720p",
    val ingestionInfo: IngestionInfo? = null
)

@JsonClass(generateAdapter = true)
data class IngestionInfo(
    val streamName: String? = null,
    val ingestionAddress: String? = null,
    val backupIngestionAddress: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveStreamStatus(
    val streamStatus: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveChatMessageItem(
    val id: String,
    val snippet: LiveChatMessageSnippet? = null,
    val authorDetails: LiveChatAuthorDetails? = null
)

@JsonClass(generateAdapter = true)
data class LiveChatMessageSnippet(
    val type: String? = null,
    val liveChatId: String? = null,
    val publishedAt: String? = null,
    val displayMessage: String? = null,
    val textMessageDetails: TextMessageDetails? = null,
    val superChatDetails: SuperChatDetails? = null,
    val superStickerDetails: SuperStickerDetails? = null,
    val newSponsorDetails: NewSponsorDetails? = null,
    val memberMilestoneChatDetails: MemberMilestoneChatDetails? = null,
    val membershipGiftingDetails: MembershipGiftingDetails? = null,
    val giftMembershipReceivedDetails: GiftMembershipReceivedDetails? = null,
    val pollDetails: PollDetails? = null,
    val messageDeletedDetails: MessageDeletedDetails? = null,
    val userBannedDetails: UserBannedDetails? = null
)

@JsonClass(generateAdapter = true)
data class SuperChatDetails(
    val amountDisplayString: String? = null,
    val userComment: String? = null,
    val currency: String? = null,
    val tier: Int? = null
)

@JsonClass(generateAdapter = true)
data class SuperStickerDetails(
    val amountDisplayString: String? = null,
    val currency: String? = null,
    val tier: Int? = null,
    val superStickerMetadata: SuperStickerMetadata? = null
)

@JsonClass(generateAdapter = true)
data class SuperStickerMetadata(
    val altText: String? = null
)

@JsonClass(generateAdapter = true)
data class NewSponsorDetails(
    val memberLevelName: String? = null,
    val isUpgrade: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class MemberMilestoneChatDetails(
    val memberLevelName: String? = null,
    val memberMonth: Int? = null,
    val userComment: String? = null
)

@JsonClass(generateAdapter = true)
data class MembershipGiftingDetails(
    val giftMembershipsCount: Int? = null,
    val giftMembershipsLevelName: String? = null
)

@JsonClass(generateAdapter = true)
data class GiftMembershipReceivedDetails(
    val memberLevelName: String? = null
)

@JsonClass(generateAdapter = true)
data class PollDetails(
    val metadata: PollMetadata? = null,
    val status: String? = null
)

@JsonClass(generateAdapter = true)
data class PollMetadata(
    val questionText: String? = null
)

@JsonClass(generateAdapter = true)
data class MessageDeletedDetails(
    val deletedMessageId: String? = null
)

@JsonClass(generateAdapter = true)
data class UserBannedDetails(
    val bannedUserDetails: BannedUserDetails? = null,
    val banType: String? = null,
    val banDurationSeconds: String? = null
)

@JsonClass(generateAdapter = true)
data class BannedUserDetails(
    val displayName: String? = null
)

@JsonClass(generateAdapter = true)
data class TextMessageDetails(
    val messageText: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveChatAuthorDetails(
    val channelId: String? = null,
    val displayName: String? = null,
    val isVerified: Boolean? = false,
    val isChatOwner: Boolean? = false,
    val isChatSponsor: Boolean? = false,
    val isChatModerator: Boolean? = false
)

@JsonClass(generateAdapter = true)
data class InsertLiveChatMessageRequest(
    val snippet: InsertLiveChatMessageSnippet
)

@JsonClass(generateAdapter = true)
data class InsertLiveChatMessageSnippet(
    val liveChatId: String,
    val type: String = "textMessageEvent",
    val textMessageDetails: TextMessageDetails
)

@JsonClass(generateAdapter = true)
data class VideoItem(
    val id: String,
    val snippet: VideoSnippet? = null,
    val statistics: VideoStatistics? = null,
    val liveStreamingDetails: LiveStreamingDetails? = null
)

@JsonClass(generateAdapter = true)
data class VideoSnippet(
    val title: String? = null,
    val description: String? = null,
    val categoryId: String? = null,
    val tags: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class VideoStatistics(
    val viewCount: String? = null,
    val likeCount: String? = null,
    val commentCount: String? = null
)

@JsonClass(generateAdapter = true)
data class LiveStreamingDetails(
    val concurrentViewers: String? = null,
    val activeLiveChatId: String? = null
)

@JsonClass(generateAdapter = true)
data class VideoUploadMetadata(
    val snippet: VideoUploadSnippet,
    val status: VideoUploadStatus
)

@JsonClass(generateAdapter = true)
data class VideoUploadSnippet(
    val title: String,
    val description: String,
    val tags: List<String> = emptyList(),
    val categoryId: String = "22"
)

@JsonClass(generateAdapter = true)
data class VideoUploadStatus(
    val privacyStatus: String = "private",
    val publishAt: String? = null,
    val selfDeclaredMadeForKids: Boolean = false
)
