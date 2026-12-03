package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiExecutionMode
import com.example.domain.model.AudioControlMode
import com.example.domain.model.FilterSensitivity
import com.example.domain.model.QuotaUsageState
import com.example.domain.model.StreamFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "livepulse_prefs")

data class StudioPreferences(
    val darkTheme: Boolean = true,
    val defaultFormat: StreamFormat = StreamFormat.HORIZONTAL_16_9,
    val videoBitrateKbps: Int = 3500,
    val localRecordingEnabled: Boolean = true,
    // TTS & Chat
    val ttsEnabled: Boolean = true,
    val ttsVoiceName: String = "",
    val ttsRate: Float = 1.05f,
    val ttsPitch: Float = 1.0f,
    val ttsVolume: Float = 0.9f,
    val ttsReadOriginPrefix: Boolean = true,
    val ttsOnlyImportantAndQuestions: Boolean = true,
    val chatNotificationsEnabled: Boolean = true,
    // Safety Filter
    val filterPreAnalysisEnabled: Boolean = true,
    val filterSensitivity: FilterSensitivity = FilterSensitivity.BALANCED,
    val filterBlockUnverified: Boolean = true,
    val filterRespectYouTubeHold: Boolean = true,
    // Audio Studio
    val audioMode: AudioControlMode = AudioControlMode.AUTOMATIC,
    val micVolume: Float = 0.9f,
    val musicVolume: Float = 0.65f,
    val duckingFloor: Float = 0f,
    val vadSensitivity: Float = 0.55f,
    // AI & History
    val aiExecutionMode: AiExecutionMode = AiExecutionMode.ADAPTIVE_LOCAL,
    val autoHighlightDetection: Boolean = true,
    val clipPreContextSec: Int = 12,
    val clipPostContextSec: Int = 18,
    val historyMaxDays: Int = 30,
    val youtubeOAuthClientId: String = ""
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val DEFAULT_FORMAT = stringPreferencesKey("default_format")
        val VIDEO_BITRATE_KBPS = intPreferencesKey("video_bitrate_kbps")
        val LOCAL_RECORDING = booleanPreferencesKey("local_recording")

        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val TTS_ORIGIN_PREFIX = booleanPreferencesKey("tts_origin_prefix")
        val TTS_ONLY_IMPORTANT = booleanPreferencesKey("tts_only_important")
        val CHAT_NOTIFS = booleanPreferencesKey("chat_notifs")

        val FILTER_PRE_ANALYSIS = booleanPreferencesKey("filter_pre_analysis")
        val FILTER_SENSITIVITY = stringPreferencesKey("filter_sensitivity")
        val FILTER_BLOCK_UNVERIFIED = booleanPreferencesKey("filter_block_unverified")
        val FILTER_RESPECT_YT = booleanPreferencesKey("filter_respect_yt")

        val AUDIO_MODE = stringPreferencesKey("audio_mode")
        val MIC_VOLUME = floatPreferencesKey("mic_volume")
        val MUSIC_VOLUME = floatPreferencesKey("music_volume")
        val DUCKING_FLOOR = floatPreferencesKey("ducking_floor_zero_mute")
        val VAD_SENSITIVITY = floatPreferencesKey("vad_sensitivity")

        val AI_MODE = stringPreferencesKey("ai_mode")
        val AUTO_HIGHLIGHTS = booleanPreferencesKey("auto_highlights")
        val CLIP_PRE_SEC = intPreferencesKey("clip_pre_sec")
        val CLIP_POST_SEC = intPreferencesKey("clip_post_sec")
        val HISTORY_MAX_DAYS = intPreferencesKey("history_max_days")
        val YT_CLIENT_ID = stringPreferencesKey("yt_oauth_client_id")

        val QUOTA_DATE = stringPreferencesKey("quota_utc_date")
        val QUOTA_UNITS = intPreferencesKey("quota_units_today")
        val QUOTA_UPLOADS = intPreferencesKey("quota_uploads_today")
        val YT_QUOTA_BLOCKED_UNTIL = longPreferencesKey("youtube_quota_blocked_until_ms")
    }

    val preferencesFlow: Flow<StudioPreferences> = context.studioDataStore.data.map { prefs ->
        StudioPreferences(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            defaultFormat = runCatching {
                StreamFormat.valueOf(prefs[Keys.DEFAULT_FORMAT] ?: StreamFormat.HORIZONTAL_16_9.name)
            }.getOrDefault(StreamFormat.HORIZONTAL_16_9),
            videoBitrateKbps = prefs[Keys.VIDEO_BITRATE_KBPS] ?: 3500,
            localRecordingEnabled = prefs[Keys.LOCAL_RECORDING] ?: true,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsVoiceName = prefs[Keys.TTS_VOICE] ?: "",
            ttsRate = prefs[Keys.TTS_RATE] ?: 1.05f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            ttsVolume = prefs[Keys.TTS_VOLUME] ?: 0.9f,
            ttsReadOriginPrefix = prefs[Keys.TTS_ORIGIN_PREFIX] ?: true,
            ttsOnlyImportantAndQuestions = prefs[Keys.TTS_ONLY_IMPORTANT] ?: true,
            chatNotificationsEnabled = prefs[Keys.CHAT_NOTIFS] ?: true,
            filterPreAnalysisEnabled = prefs[Keys.FILTER_PRE_ANALYSIS] ?: true,
            filterSensitivity = runCatching {
                FilterSensitivity.valueOf(prefs[Keys.FILTER_SENSITIVITY] ?: FilterSensitivity.BALANCED.name)
            }.getOrDefault(FilterSensitivity.BALANCED),
            filterBlockUnverified = prefs[Keys.FILTER_BLOCK_UNVERIFIED] ?: true,
            filterRespectYouTubeHold = prefs[Keys.FILTER_RESPECT_YT] ?: true,
            audioMode = runCatching {
                AudioControlMode.valueOf(prefs[Keys.AUDIO_MODE] ?: AudioControlMode.AUTOMATIC.name)
            }.getOrDefault(AudioControlMode.AUTOMATIC),
            micVolume = prefs[Keys.MIC_VOLUME] ?: 0.9f,
            musicVolume = prefs[Keys.MUSIC_VOLUME] ?: 0.65f,
            duckingFloor = prefs[Keys.DUCKING_FLOOR] ?: 0f,
            vadSensitivity = prefs[Keys.VAD_SENSITIVITY] ?: 0.55f,
            aiExecutionMode = runCatching {
                AiExecutionMode.valueOf(prefs[Keys.AI_MODE] ?: AiExecutionMode.ADAPTIVE_LOCAL.name)
            }.getOrDefault(AiExecutionMode.ADAPTIVE_LOCAL),
            autoHighlightDetection = prefs[Keys.AUTO_HIGHLIGHTS] ?: true,
            clipPreContextSec = prefs[Keys.CLIP_PRE_SEC] ?: 12,
            clipPostContextSec = prefs[Keys.CLIP_POST_SEC] ?: 18,
            historyMaxDays = prefs[Keys.HISTORY_MAX_DAYS] ?: 30,
            youtubeOAuthClientId = prefs[Keys.YT_CLIENT_ID] ?: ""
        )
    }

    val quotaUsageFlow: Flow<QuotaUsageState> = context.studioDataStore.data.map { prefs ->
        val today = currentUtcDateKey()
        val storedDate = prefs[Keys.QUOTA_DATE] ?: today
        if (storedDate != today) {
            QuotaUsageState(usedUnitsToday = 0, uploadsToday = 0, utcDateKey = today)
        } else {
            QuotaUsageState(
                usedUnitsToday = prefs[Keys.QUOTA_UNITS] ?: 0,
                uploadsToday = prefs[Keys.QUOTA_UPLOADS] ?: 0,
                utcDateKey = today
            )
        }
    }

    suspend fun updatePreferences(transform: (StudioPreferences) -> StudioPreferences) {
        context.studioDataStore.edit { prefs ->
            val current = StudioPreferences(
                darkTheme = prefs[Keys.DARK_THEME] ?: true,
                defaultFormat = runCatching {
                    StreamFormat.valueOf(prefs[Keys.DEFAULT_FORMAT] ?: StreamFormat.HORIZONTAL_16_9.name)
                }.getOrDefault(StreamFormat.HORIZONTAL_16_9),
                videoBitrateKbps = prefs[Keys.VIDEO_BITRATE_KBPS] ?: 3500,
                localRecordingEnabled = prefs[Keys.LOCAL_RECORDING] ?: true,
                ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
                ttsVoiceName = prefs[Keys.TTS_VOICE] ?: "",
                ttsRate = prefs[Keys.TTS_RATE] ?: 1.05f,
                ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
                ttsVolume = prefs[Keys.TTS_VOLUME] ?: 0.9f,
                ttsReadOriginPrefix = prefs[Keys.TTS_ORIGIN_PREFIX] ?: true,
                ttsOnlyImportantAndQuestions = prefs[Keys.TTS_ONLY_IMPORTANT] ?: true,
                chatNotificationsEnabled = prefs[Keys.CHAT_NOTIFS] ?: true,
                filterPreAnalysisEnabled = prefs[Keys.FILTER_PRE_ANALYSIS] ?: true,
                filterSensitivity = runCatching {
                    FilterSensitivity.valueOf(prefs[Keys.FILTER_SENSITIVITY] ?: FilterSensitivity.BALANCED.name)
                }.getOrDefault(FilterSensitivity.BALANCED),
                filterBlockUnverified = prefs[Keys.FILTER_BLOCK_UNVERIFIED] ?: true,
                filterRespectYouTubeHold = prefs[Keys.FILTER_RESPECT_YT] ?: true,
                audioMode = runCatching {
                    AudioControlMode.valueOf(prefs[Keys.AUDIO_MODE] ?: AudioControlMode.AUTOMATIC.name)
                }.getOrDefault(AudioControlMode.AUTOMATIC),
                micVolume = prefs[Keys.MIC_VOLUME] ?: 0.9f,
                musicVolume = prefs[Keys.MUSIC_VOLUME] ?: 0.65f,
                duckingFloor = prefs[Keys.DUCKING_FLOOR] ?: 0.25f,
                vadSensitivity = prefs[Keys.VAD_SENSITIVITY] ?: 0.55f,
                aiExecutionMode = runCatching {
                    AiExecutionMode.valueOf(prefs[Keys.AI_MODE] ?: AiExecutionMode.ADAPTIVE_LOCAL.name)
                }.getOrDefault(AiExecutionMode.ADAPTIVE_LOCAL),
                autoHighlightDetection = prefs[Keys.AUTO_HIGHLIGHTS] ?: true,
                clipPreContextSec = prefs[Keys.CLIP_PRE_SEC] ?: 12,
                clipPostContextSec = prefs[Keys.CLIP_POST_SEC] ?: 18,
                historyMaxDays = prefs[Keys.HISTORY_MAX_DAYS] ?: 30,
                youtubeOAuthClientId = prefs[Keys.YT_CLIENT_ID] ?: ""
            )
            val updated = transform(current)
            prefs[Keys.DARK_THEME] = updated.darkTheme
            prefs[Keys.DEFAULT_FORMAT] = updated.defaultFormat.name
            prefs[Keys.VIDEO_BITRATE_KBPS] = updated.videoBitrateKbps
            prefs[Keys.LOCAL_RECORDING] = updated.localRecordingEnabled
            prefs[Keys.TTS_ENABLED] = updated.ttsEnabled
            prefs[Keys.TTS_VOICE] = updated.ttsVoiceName
            prefs[Keys.TTS_RATE] = updated.ttsRate
            prefs[Keys.TTS_PITCH] = updated.ttsPitch
            prefs[Keys.TTS_VOLUME] = updated.ttsVolume
            prefs[Keys.TTS_ORIGIN_PREFIX] = updated.ttsReadOriginPrefix
            prefs[Keys.TTS_ONLY_IMPORTANT] = updated.ttsOnlyImportantAndQuestions
            prefs[Keys.CHAT_NOTIFS] = updated.chatNotificationsEnabled
            prefs[Keys.FILTER_PRE_ANALYSIS] = updated.filterPreAnalysisEnabled
            prefs[Keys.FILTER_SENSITIVITY] = updated.filterSensitivity.name
            prefs[Keys.FILTER_BLOCK_UNVERIFIED] = updated.filterBlockUnverified
            prefs[Keys.FILTER_RESPECT_YT] = updated.filterRespectYouTubeHold
            prefs[Keys.AUDIO_MODE] = updated.audioMode.name
            prefs[Keys.MIC_VOLUME] = updated.micVolume
            prefs[Keys.MUSIC_VOLUME] = updated.musicVolume
            prefs[Keys.DUCKING_FLOOR] = updated.duckingFloor
            prefs[Keys.VAD_SENSITIVITY] = updated.vadSensitivity
            prefs[Keys.AI_MODE] = updated.aiExecutionMode.name
            prefs[Keys.AUTO_HIGHLIGHTS] = updated.autoHighlightDetection
            prefs[Keys.CLIP_PRE_SEC] = updated.clipPreContextSec
            prefs[Keys.CLIP_POST_SEC] = updated.clipPostContextSec
            prefs[Keys.HISTORY_MAX_DAYS] = updated.historyMaxDays
            prefs[Keys.YT_CLIENT_ID] = updated.youtubeOAuthClientId.trim()
        }
    }

    suspend fun recordQuotaUsage(units: Int, isUpload: Boolean = false) {
        val today = currentUtcDateKey()
        context.studioDataStore.edit { prefs ->
            val storedDate = prefs[Keys.QUOTA_DATE] ?: today
            val currentUnits = if (storedDate == today) (prefs[Keys.QUOTA_UNITS] ?: 0) else 0
            val currentUploads = if (storedDate == today) (prefs[Keys.QUOTA_UPLOADS] ?: 0) else 0
            prefs[Keys.QUOTA_DATE] = today
            prefs[Keys.QUOTA_UNITS] = currentUnits + units
            prefs[Keys.QUOTA_UPLOADS] = currentUploads + if (isUpload) 1 else 0
        }
    }

    /**
     * Returns the persisted YouTube API quota lock, clearing it automatically
     * after the next Pacific-time daily quota reset.
     */
    suspend fun getYouTubeQuotaBlockedUntilMs(): Long? {
        val blockedUntil = context.studioDataStore.data.first()[Keys.YT_QUOTA_BLOCKED_UNTIL]
            ?: return null
        if (System.currentTimeMillis() >= blockedUntil) {
            context.studioDataStore.edit { it.remove(Keys.YT_QUOTA_BLOCKED_UNTIL) }
            return null
        }
        return blockedUntil
    }

    /** Persist a circuit breaker until YouTube's next daily quota reset. */
    suspend fun blockYouTubeQuotaUntilDailyReset(): Long {
        val blockedUntil = com.example.network.YouTubeQuotaPolicy.nextDailyResetAtMs()
        context.studioDataStore.edit { it[Keys.YT_QUOTA_BLOCKED_UNTIL] = blockedUntil }
        return blockedUntil
    }

    private fun currentUtcDateKey(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }
}
