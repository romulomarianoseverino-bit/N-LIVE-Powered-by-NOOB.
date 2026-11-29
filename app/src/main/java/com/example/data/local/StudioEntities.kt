package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.MessageClassification
import com.example.domain.model.ModerationStatus
import com.example.domain.model.MomentTriggerReason
import com.example.domain.model.PublicationStatus
import com.example.domain.model.StreamFormat
import com.example.domain.model.StreamLifecycleState

@Entity(tableName = "broadcast_sessions")
data class BroadcastSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val youtubeBroadcastId: String? = null,
    val youtubeStreamId: String? = null,
    val activeLiveChatId: String? = null,
    val ingestUrl: String? = null,
    val streamKeyMasked: String? = null,
    val format: String = StreamFormat.HORIZONTAL_16_9.name,
    val title: String,
    val description: String = "",
    val categoryId: String = "20",
    val privacyStatus: String = "unlisted",
    val thumbnailUri: String? = null,
    val localRecordingPath: String? = null,
    val lifecycleState: String = StreamLifecycleState.IDLE.name,
    val startedAtMs: Long = System.currentTimeMillis(),
    val endedAtMs: Long? = null,
    val durationSeconds: Long = 0L,
    val concurrentViewersPeak: Int? = null,
    val totalMessagesCount: Int = 0,
    val filteredMessagesCount: Int = 0,
    val highlightsCount: Int = 0
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: Long,
    val originFormat: String = StreamFormat.HORIZONTAL_16_9.name,
    val authorName: String,
    val authorChannelId: String = "",
    val isOwner: Boolean = false,
    val isModerator: Boolean = false,
    val isSponsor: Boolean = false,
    val text: String,
    val classification: String = MessageClassification.NORMAL.name,
    val moderationStatus: String = ModerationStatus.APPROVED.name,
    val filterReason: String = "",
    val relevanceScore: Float = 0.3f,
    val safetyRiskScore: Float = 0.0f,
    val readByTts: Boolean = false,
    val youtubePublishedAt: String = "",
    val receivedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "highlight_moments")
data class HighlightMomentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val title: String,
    val triggerReason: String = MomentTriggerReason.MANUAL_MARK.name,
    val sourceVideoPath: String? = null,
    val sourceFormat: String = StreamFormat.HORIZONTAL_16_9.name,
    val momentOffsetMs: Long = 0L,
    val preContextMs: Long = 12_000L,
    val postContextMs: Long = 18_000L,
    val score: Float = 0.8f,
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "video_clips")
data class VideoClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val momentId: Long? = null,
    val sessionId: Long? = null,
    val title: String,
    val description: String = "",
    val hashtags: String = "#Shorts #Live",
    val subtitleText: String = "",
    val sourceUri: String,
    val exportedFilePath: String? = null,
    val mediaStoreUri: String? = null,
    val startMs: Long = 0L,
    val endMs: Long = 15_000L,
    val convertToVertical916: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "publication_items")
data class PublicationItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clipId: Long? = null,
    val title: String,
    val description: String = "",
    val hashtags: String = "",
    val localVideoPath: String? = null,
    val targetFormat: String = StreamFormat.VERTICAL_9_16.name,
    val scheduledAtMs: Long? = null,
    val status: String = PublicationStatus.PREPARED.name,
    val youtubeVideoId: String? = null,
    val lastError: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "system_logs")
data class SystemLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val tag: String,
    val level: String,
    val message: String,
    val createdAtMs: Long = System.currentTimeMillis()
)
