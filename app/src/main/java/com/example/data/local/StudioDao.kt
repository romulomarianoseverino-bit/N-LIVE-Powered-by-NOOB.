package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioDao {

    // Broadcast Sessions
    @Query("SELECT * FROM broadcast_sessions ORDER BY startedAtMs DESC")
    fun observeAllSessions(): Flow<List<BroadcastSessionEntity>>

    @Query("SELECT * FROM broadcast_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): BroadcastSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: BroadcastSessionEntity): Long

    @Update
    suspend fun updateSession(session: BroadcastSessionEntity)

    @Query("DELETE FROM broadcast_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    // Chat Messages (deduplicated by platform/local primary key id)
    @Query("SELECT * FROM chat_messages ORDER BY receivedAtMs DESC LIMIT 300")
    fun observeAllChatMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE moderationStatus = 'APPROVED' ORDER BY receivedAtMs DESC LIMIT 250")
    fun observeApprovedMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE moderationStatus != 'APPROVED' ORDER BY receivedAtMs DESC LIMIT 200")
    fun observeHeldMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM chat_messages WHERE id = :id)")
    suspend fun messageExists(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessageIfAbsent(message: ChatMessageEntity): Long

    @Query("UPDATE chat_messages SET classification = :classification, moderationStatus = :moderationStatus, filterReason = :filterReason, relevanceScore = :relevanceScore, safetyRiskScore = :safetyRiskScore WHERE id = :id")
    suspend fun updateMessageAnalysis(
        id: String,
        classification: String,
        moderationStatus: String,
        filterReason: String,
        relevanceScore: Float,
        safetyRiskScore: Float
    )

    @Query("UPDATE chat_messages SET moderationStatus = :status, readByTts = :readByTts WHERE id = :id")
    suspend fun updateMessageModeration(id: String, status: String, readByTts: Boolean)

    // Atomically claim a message for TTS so concurrent approvals cannot enqueue it twice.
    @Query("UPDATE chat_messages SET readByTts = 1 WHERE id = :id AND readByTts = 0")
    suspend fun claimMessageForTts(id: String): Int

    // Approval and TTS claim happen in one database write; repeated taps become no-ops.
    @Query("UPDATE chat_messages SET moderationStatus = 'APPROVED', readByTts = 1 WHERE id = :id AND readByTts = 0")
    suspend fun approveMessageForTtsIfUnread(id: String): Int

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSessionMessages(sessionId: Long)

    // Highlight Moments
    @Query("SELECT * FROM highlight_moments ORDER BY createdAtMs DESC")
    fun observeAllMoments(): Flow<List<HighlightMomentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMoment(moment: HighlightMomentEntity): Long

    @Query("DELETE FROM highlight_moments WHERE id = :id")
    suspend fun deleteMoment(id: Long)

    // Video Clips
    @Query("SELECT * FROM video_clips ORDER BY createdAtMs DESC")
    fun observeAllClips(): Flow<List<VideoClipEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(clip: VideoClipEntity): Long

    @Update
    suspend fun updateClip(clip: VideoClipEntity)

    @Query("DELETE FROM video_clips WHERE id = :id")
    suspend fun deleteClip(id: Long)

    // Publication Queue & Calendar
    @Query("SELECT * FROM publication_items ORDER BY COALESCE(scheduledAtMs, updatedAtMs) ASC")
    fun observeAllPublications(): Flow<List<PublicationItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPublication(item: PublicationItemEntity): Long

    @Update
    suspend fun updatePublication(item: PublicationItemEntity)

    @Query("DELETE FROM publication_items WHERE id = :id")
    suspend fun deletePublication(id: Long)

    // System Logs
    @Query("SELECT * FROM system_logs ORDER BY createdAtMs DESC LIMIT 150")
    fun observeLogs(): Flow<List<SystemLogEntity>>

    @Insert
    suspend fun insertLog(log: SystemLogEntity)

    @Query("DELETE FROM system_logs")
    suspend fun clearLogs()
}
