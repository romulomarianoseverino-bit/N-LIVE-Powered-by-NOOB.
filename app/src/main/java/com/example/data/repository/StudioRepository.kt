package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.BroadcastSessionEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.HighlightMomentEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PublicationItemEntity
import com.example.data.local.SecureTokenStore
import com.example.data.local.StudioDao
import com.example.data.local.StudioPreferences
import com.example.data.local.SystemLogEntity
import com.example.data.local.VideoClipEntity
import com.example.domain.model.AiAnalysisResult
import com.example.domain.model.MessageClassification
import com.example.domain.model.ModerationStatus
import com.example.domain.model.MomentTriggerReason
import com.example.domain.model.PublicationStatus
import com.example.domain.model.QuotaUsageState
import com.example.domain.model.StreamFormat
import com.example.domain.model.StreamLifecycleState
import com.example.domain.model.YouTubeAccountState
import com.example.engine.LocalAiAnalyzer
import com.example.engine.SmartTtsManager
import com.example.engine.TtsQueueItem
import com.example.network.InsertLiveChatMessageRequest
import com.example.network.InsertLiveChatMessageSnippet
import com.example.network.LiveBroadcastContentDetails
import com.example.network.LiveBroadcastResource
import com.example.network.LiveBroadcastSnippet
import com.example.network.LiveBroadcastStatus
import com.example.network.LiveStreamCdn
import com.example.network.LiveStreamResource
import com.example.network.LiveStreamSnippet
import com.example.network.TextMessageDetails
import com.example.network.VideoUploadMetadata
import com.example.network.VideoUploadSnippet
import com.example.network.VideoUploadStatus
import com.example.network.YouTubeApiService
import com.example.network.YouTubeOAuthManager
import com.example.network.YouTubeQuotaPolicy
import com.example.service.LiveStreamForegroundService
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class StudioRepository(
    private val context: Context,
    private val dao: StudioDao,
    private val prefsRepo: PreferencesRepository,
    private val tokenStore: SecureTokenStore,
    private val apiService: YouTubeApiService,
    private val oauthManager: YouTubeOAuthManager,
    val aiAnalyzer: LocalAiAnalyzer,
    val ttsManager: SmartTtsManager
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    val sessionsFlow: Flow<List<BroadcastSessionEntity>> = dao.observeAllSessions()
    val allMessagesFlow: Flow<List<ChatMessageEntity>> = dao.observeAllChatMessages()
    val approvedMessagesFlow: Flow<List<ChatMessageEntity>> = dao.observeApprovedMessages()
    val heldMessagesFlow: Flow<List<ChatMessageEntity>> = dao.observeHeldMessages()
    val momentsFlow: Flow<List<HighlightMomentEntity>> = dao.observeAllMoments()
    val clipsFlow: Flow<List<VideoClipEntity>> = dao.observeAllClips()
    val publicationsFlow: Flow<List<PublicationItemEntity>> = dao.observeAllPublications()
    val logsFlow: Flow<List<SystemLogEntity>> = dao.observeLogs()
    val preferencesFlow: Flow<StudioPreferences> = prefsRepo.preferencesFlow
    val quotaFlow: Flow<QuotaUsageState> = prefsRepo.quotaUsageFlow

    private val _liveConcurrentViewers = MutableStateFlow<Int?>(null)
    val liveConcurrentViewers: StateFlow<Int?> = _liveConcurrentViewers.asStateFlow()
    private val _liveLikeCount = MutableStateFlow<Int?>(null)
    val liveLikeCount: StateFlow<Int?> = _liveLikeCount.asStateFlow()

    private val _accountState = MutableStateFlow(YouTubeAccountState())
    val accountState: StateFlow<YouTubeAccountState> = _accountState.asStateFlow()

    init {
        refreshAccountStateSync()
    }

    fun refreshAccountStateSync() {
        val tokens = tokenStore.loadTokens()
        _accountState.value = YouTubeAccountState(
            isConnected = tokens.accessToken.isNotBlank() || tokens.refreshToken.isNotBlank(),
            channelId = tokens.channelId,
            channelTitle = tokens.channelTitle.ifBlank { "Canal YouTube Conectado" },
            clientIdConfigured = false,
            statusMessage = if (tokens.accessToken.isNotBlank() || tokens.refreshToken.isNotBlank()) {
                "Conectado ao YouTube via OAuth 2.0"
            } else {
                "Modo local ativo — conecte sua conta YouTube via OAuth 2.0 nas configurações"
            }
        )
    }

    suspend fun logEvent(tag: String, level: String, message: String) {
        dao.insertLog(SystemLogEntity(tag = tag, level = level, message = message))
    }

    suspend fun updatePreferences(transform: (StudioPreferences) -> StudioPreferences) {
        prefsRepo.updatePreferences(transform)
    }

    suspend fun createLocalOrYouTubeBroadcast(
        format: StreamFormat,
        title: String,
        description: String,
        categoryId: String,
        privacyStatus: String,
        thumbnailUri: String?
    ): BroadcastSessionEntity {
        val blockedUntil = prefsRepo.getYouTubeQuotaBlockedUntilMs()
        if (blockedUntil != null) {
            val blockedSession = BroadcastSessionEntity(
                format = format.name,
                title = title.ifBlank { "Live ${format.shortLabel}" },
                description = description,
                categoryId = categoryId,
                privacyStatus = privacyStatus,
                thumbnailUri = thumbnailUri,
                lifecycleState = StreamLifecycleState.ERROR.name
            )
            val blockedId = dao.insertSession(blockedSession)
            logEvent(
                "YouTubeAPI",
                "WARNING",
                "A cota diária da API do YouTube foi esgotada. O N LIVE suspendeu novas tentativas de criação até a renovação diária."
            )
            return blockedSession.copy(id = blockedId)
        }

        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId)

        if (token == null) {
            val localSession = BroadcastSessionEntity(
                format = format.name,
                title = title.ifBlank { "Live ${format.shortLabel} Local" },
                description = description,
                categoryId = categoryId,
                privacyStatus = privacyStatus,
                thumbnailUri = thumbnailUri,
                lifecycleState = StreamLifecycleState.PREPARING.name
            )
            val id = dao.insertSession(localSession)
            logEvent("Broadcast", "INFO", "Sessão local #${id} criada (${format.shortLabel}). Sem OAuth ativo para ingestão YouTube.")
            return localSession.copy(id = id)
        }

        // Create real YouTube liveBroadcast + liveStream and bind them
        val isoNow = iso8601UtcNow()
        val broadcastReq = LiveBroadcastResource(
            snippet = LiveBroadcastSnippet(
                title = title.ifBlank { "Transmissão LivePulse" },
                description = description,
                scheduledStartTime = isoNow
            ),
            status = LiveBroadcastStatus(
                privacyStatus = privacyStatus,
                selfDeclaredMadeForKids = false
            ),
            contentDetails = LiveBroadcastContentDetails(
                enableAutoStart = true,
                enableAutoStop = true,
                enableDvr = true
            )
        )
        val bResp = apiService.insertLiveBroadcast("Bearer $token", body = broadcastReq)
        prefsRepo.recordQuotaUsage(1)
        val broadcastErrorBody = if (!bResp.isSuccessful) {
            runCatching { bResp.errorBody()?.string() }.getOrNull()
        } else null
        val quotaExceeded = YouTubeQuotaPolicy.isQuotaExceeded(bResp.code(), broadcastErrorBody)
        if (quotaExceeded) {
            prefsRepo.blockYouTubeQuotaUntilDailyReset()
        }

        if (!bResp.isSuccessful || bResp.body()?.id == null) {
            // Never persist arbitrary API error bodies; they may contain private server details.
            val safeMessage = if (quotaExceeded) {
                "A cota diária da API do YouTube foi esgotada. Novas tentativas de criação foram suspensas até a renovação diária."
            } else {
                "Falha ao criar liveBroadcast (HTTP ${bResp.code()})."
            }
            logEvent("YouTubeAPI", if (quotaExceeded) "WARNING" else "ERROR", safeMessage)
            val fallback = BroadcastSessionEntity(
                format = format.name,
                title = title,
                description = description,
                categoryId = categoryId,
                privacyStatus = privacyStatus,
                thumbnailUri = thumbnailUri,
                lifecycleState = StreamLifecycleState.ERROR.name
            )
            val id = dao.insertSession(fallback)
            return fallback.copy(id = id)
        }

        val broadcast = bResp.body()!!
        val streamReq = LiveStreamResource(
            snippet = LiveStreamSnippet(title = "${title.take(40)} (${format.shortLabel})"),
            cdn = LiveStreamCdn(
                frameRate = "30fps",
                ingestionType = "rtmp",
                resolution = if (format == StreamFormat.HORIZONTAL_16_9) "720p" else "720p"
            )
        )
        val sResp = apiService.insertLiveStream("Bearer $token", body = streamReq)
        prefsRepo.recordQuotaUsage(1)

        val stream = sResp.body()
        if (!sResp.isSuccessful || stream?.id.isNullOrBlank()) {
            // Keep the HTTP status only; never store arbitrary response bodies in local logs.
            logEvent("YouTubeAPI", "ERROR", "Falha ao criar o fluxo RTMP (HTTP ${sResp.code()}).")
            val failedSession = BroadcastSessionEntity(
                youtubeBroadcastId = broadcast.id,
                format = format.name,
                title = title,
                description = description,
                categoryId = categoryId,
                privacyStatus = privacyStatus,
                thumbnailUri = thumbnailUri,
                lifecycleState = StreamLifecycleState.ERROR.name
            )
            val failedId = dao.insertSession(failedSession)
            return failedSession.copy(id = failedId)
        }

        val boundResp = runCatching {
            prefsRepo.recordQuotaUsage(1)
            apiService.bindBroadcastToStream(
                "Bearer $token",
                broadcastId = broadcast.id!!,
                streamId = stream!!.id!!
            )
        }.getOrElse { error ->
            logEvent("YouTubeAPI", "ERROR", "Falha ao vincular live e fluxo RTMP: " + error.localizedMessage)
            null
        }?.takeIf { it.isSuccessful }?.body()

        if (boundResp == null) {
            val failedSession = BroadcastSessionEntity(
                youtubeBroadcastId = broadcast.id,
                youtubeStreamId = stream?.id,
                format = format.name,
                title = title,
                description = description,
                categoryId = categoryId,
                privacyStatus = privacyStatus,
                thumbnailUri = thumbnailUri,
                lifecycleState = StreamLifecycleState.ERROR.name
            )
            val failedId = dao.insertSession(failedSession)
            logEvent("YouTubeAPI", "ERROR", "O YouTube não confirmou o vínculo entre a transmissão e o fluxo RTMP.")
            return failedSession.copy(id = failedId)
        }

        val ingestion = stream?.cdn?.ingestionInfo
        val fullIngestUrl = if (!ingestion?.ingestionAddress.isNullOrBlank() && !ingestion?.streamName.isNullOrBlank()) {
            "${ingestion!!.ingestionAddress}/${ingestion.streamName}"
        } else null

        // Optional thumbnail upload if user picked a cover photo
        if (!thumbnailUri.isNullOrBlank() && broadcast.id != null) {
            uploadThumbnailIfPossible(token, broadcast.id, Uri.parse(thumbnailUri))
        }

        val saved = BroadcastSessionEntity(
            youtubeBroadcastId = broadcast.id,
            youtubeStreamId = stream?.id,
            activeLiveChatId = boundResp?.snippet?.liveChatId ?: broadcast.snippet?.liveChatId,
            ingestUrl = fullIngestUrl,
            streamKeyMasked = ingestion?.streamName?.takeLast(4)?.let { "••••$it" },
            format = format.name,
            title = title,
            description = description,
            categoryId = categoryId,
            privacyStatus = privacyStatus,
            thumbnailUri = thumbnailUri,
            lifecycleState = StreamLifecycleState.PREPARING.name
        )
        val id = dao.insertSession(saved.copy(ingestUrl = null))
        logEvent("YouTubeAPI", "INFO", "Transmissão YouTube criada: ${broadcast.id} (${format.shortLabel})")
        return saved.copy(id = id)
    }

    suspend fun transitionYouTubeBroadcast(
        session: BroadcastSessionEntity,
        targetState: StreamLifecycleState
    ): Result<Unit> {
        val ytId = session.youtubeBroadcastId

        // The broadcast is created with enableAutoStart=true and enableAutoStop=true.
        // YouTube therefore performs LIVE when RTMP ingestion starts and COMPLETE
        // after ingestion stops. Sending explicit transitions here races that
        // automatic lifecycle and can produce HTTP 403 invalidTransition.
        // Keep the local lifecycle in sync without duplicating those remote commands.
        val remoteResult = if (ytId.isNullOrBlank() ||
            targetState == StreamLifecycleState.LIVE ||
            targetState == StreamLifecycleState.ENDED
        ) {
            Result.success(Unit)
        } else {
            val ytStatus = when (targetState) {
                StreamLifecycleState.TESTING -> "testing"
                else -> null
            }
            if (ytStatus == null) {
                Result.success(Unit)
            } else {
                runCatching {
                    val prefs = prefsRepo.preferencesFlow.first()
                    val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId)
                        ?: throw IllegalStateException("A autenticação do YouTube expirou. Reconecte a conta e tente novamente.")
                    val response = apiService.transitionBroadcast("Bearer $token", ytStatus, ytId)
                    if (!response.isSuccessful) {
                        // Avoid persisting arbitrary server response bodies in session logs or UI state.
                        throw IllegalStateException(
                            "O YouTube recusou a transição para $ytStatus (HTTP ${response.code()})."
                        )
                    }
                    prefsRepo.recordQuotaUsage(1)
                }
            }
        }

        val updated = session.copy(
            lifecycleState = targetState.name,
            endedAtMs = if (targetState == StreamLifecycleState.ENDED) System.currentTimeMillis() else session.endedAtMs,
            durationSeconds = if (targetState == StreamLifecycleState.ENDED) {
                ((System.currentTimeMillis() - session.startedAtMs) / 1000L).coerceAtLeast(0L)
            } else session.durationSeconds
        )
        persistSession(updated)

        remoteResult.onFailure {
            logEvent("YouTubeAPI", "ERROR", "Não foi possível atualizar a transmissão ${ytId ?: "local"} para ${targetState.name}: ${it.localizedMessage}")
        }
        return remoteResult
    }

    suspend fun updateSession(session: BroadcastSessionEntity) {
        persistSession(session)
    }

    /** Keeps RTMP ingest credentials only in the active in-memory session. */
    private suspend fun persistSession(session: BroadcastSessionEntity) {
        dao.updateSession(session.copy(ingestUrl = null))
    }

    /**
     * Recovers the active chat ID from the broadcast resource when the bind response
     * did not include it. The caller throttles this lookup to avoid unnecessary quota use.
     */
    suspend fun refreshActiveLiveChatId(session: BroadcastSessionEntity): BroadcastSessionEntity {
        if (!session.activeLiveChatId.isNullOrBlank()) return session
        val broadcastId = session.youtubeBroadcastId
        if (broadcastId.isNullOrBlank()) return session

        return runCatching {
            val prefs = prefsRepo.preferencesFlow.first()
            val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId) ?: return@runCatching session
            val response = apiService.listLiveBroadcasts(
                bearer = "Bearer $token",
                broadcastId = broadcastId
            )
            prefsRepo.recordQuotaUsage(1)
            if (!response.isSuccessful) {
                logEvent("ChatAPI", "WARN", "Não foi possível recuperar o chat da transmissão (${response.code()}).")
                return@runCatching session
            }

            val chatId = response.body()?.items?.firstOrNull()?.snippet?.liveChatId
            if (chatId.isNullOrBlank()) return@runCatching session

            val updated = session.copy(activeLiveChatId = chatId)
            persistSession(updated)
            logEvent("ChatAPI", "INFO", "ID do chat ao vivo recuperado da transmissão.")
            updated
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            logEvent("ChatAPI", "WARN", "Falha ao recuperar o ID do chat: ${error.localizedMessage}")
            session
        }
    }

    suspend fun pollYouTubeLiveChat(
        session: BroadcastSessionEntity,
        pageToken: String?
    ): Pair<String?, Long>? {
        val chatId = session.activeLiveChatId ?: return null
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId) ?: return null

        val resp = apiService.listLiveChatMessages("Bearer $token", liveChatId = chatId, pageToken = pageToken)
        prefsRepo.recordQuotaUsage(5)
        if (!resp.isSuccessful) {
            logEvent("ChatAPI", "WARN", "Erro ao consultar chat (${resp.code()})")
            return null
        }

        val body = resp.body() ?: return null
        val format = runCatching { StreamFormat.valueOf(session.format) }.getOrDefault(StreamFormat.HORIZONTAL_16_9)
        coroutineScope {
            body.items.map { item ->
                async {
            val snippet = item.snippet
            val type = snippet?.type.orEmpty()
            val displayText = snippet?.displayMessage
                ?: snippet?.textMessageDetails?.messageText
                ?: ""
            val author = item.authorDetails?.displayName ?: "Espectador"
            val eventDetails = when (type) {
                "superChatEvent" -> snippet?.superChatDetails?.let { details ->
                    listOfNotNull(details.amountDisplayString, details.userComment?.takeIf { it.isNotBlank() }).joinToString(" — ")
                }.orEmpty()
                "superStickerEvent" -> snippet?.superStickerDetails?.let { details ->
                    listOfNotNull(details.amountDisplayString, details.altText?.takeIf { it.isNotBlank() }).joinToString(" — ")
                }.orEmpty()
                "newSponsorEvent" -> snippet?.newSponsorDetails?.memberLevelName?.let { "Nível: $it" }.orEmpty()
                "memberMilestoneChatEvent" -> snippet?.memberMilestoneChatDetails?.let { details ->
                    listOfNotNull(
                        details.memberLevelName?.let { "Nível: $it" },
                        details.memberMonth?.let { "$it meses como membro" },
                        details.userComment?.takeIf { it.isNotBlank() }
                    ).joinToString(" — ")
                }.orEmpty()
                "membershipGiftingEvent" -> snippet?.membershipGiftingDetails?.let { details ->
                    listOfNotNull(
                        details.giftMembershipsCount?.let { "$it presente(s) de membro" },
                        details.giftMembershipsLevelName?.let { "Nível: $it" }
                    ).joinToString(" — ")
                }.orEmpty()
                "giftMembershipReceivedEvent" -> snippet?.giftMembershipReceivedDetails?.memberLevelName?.let { "Presente recebido — nível: $it" }.orEmpty()
                "giftEvent" -> snippet?.giftDetails?.let { details ->
                    listOfNotNull(
                        details.giftName?.takeIf { it.isNotBlank() },
                        details.jewelsAmount?.let { "$it Joias" },
                        details.altText?.takeIf { it.isNotBlank() }
                    ).joinToString(" — ")
                }.orEmpty()
                "fanFundingEvent" -> snippet?.fanFundingEventDetails?.let { details ->
                    listOfNotNull(details.amountDisplayString, details.userComment?.takeIf { it.isNotBlank() }).joinToString(" — ")
                }.orEmpty()
                else -> ""
            }
            val messageText = displayText.ifBlank { eventDetails.ifBlank { type } }
            val isNewMessage = !dao.messageExists(item.id)
            ingestChatMessage(
                messageId = item.id,
                sessionId = session.id,
                originFormat = format,
                authorName = author,
                authorChannelId = item.authorDetails?.channelId.orEmpty(),
                isOwner = item.authorDetails?.isChatOwner == true,
                isModerator = item.authorDetails?.isChatModerator == true,
                isSponsor = item.authorDetails?.isChatSponsor == true,
                text = messageText,
                youtubeModerationState = null,
                youtubePublishedAt = snippet?.publishedAt.orEmpty()
            )

            val eventTitle = when (type) {
                "superChatEvent" -> "Super Chat recebido"
                "superStickerEvent" -> "Super Sticker recebido"
                "newSponsorEvent" -> "Novo membro do canal"
                "memberMilestoneChatEvent" -> "Mensagem de membro"
                "membershipGiftingEvent" -> "Presentes de membros"
                "giftMembershipReceivedEvent" -> "Presente de membro recebido"
                "giftEvent" -> "Presente virtual recebido"
                "fanFundingEvent" -> "Apoio recebido"
                "pollEvent" -> "Enquete no chat"
                "messageDeletedEvent" -> "Mensagem removida do chat"
                "messageRetractedEvent" -> "Mensagem retirada do chat"
                "userBannedEvent" -> "Ação de moderação no chat"
                "chatEndedEvent" -> "Chat encerrado"
                "sponsorOnlyModeStartedEvent" -> "Modo somente para membros ativado"
                "sponsorOnlyModeEndedEvent" -> "Modo somente para membros desativado"
                else -> if (type.isNotBlank() && type != "textMessageEvent" && type != "tombstone") {
                    "Evento do YouTube: $type"
                } else null
            }
            if (isNewMessage && eventTitle != null) {
                LiveStreamForegroundService.postChatOrMomentAlert(
                    context = context,
                    title = eventTitle,
                    body = listOf(author, eventDetails.ifBlank { messageText })
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" — "),
                    notificationId = item.id.hashCode() and 0x7fffffff
                )
                }
            }
        }.awaitAll()
        }

        val nextDelay = (body.pollingIntervalMillis ?: 5000L).coerceAtLeast(3000L)
        return body.nextPageToken to nextDelay
    }

    suspend fun fetchLiveConcurrentViewers(session: BroadcastSessionEntity): Int? {
        val videoId = session.youtubeBroadcastId
        if (videoId.isNullOrBlank()) {
            _liveConcurrentViewers.value = null
            _liveLikeCount.value = null
            return null
        }
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId) ?: run { _liveConcurrentViewers.value = null; _liveLikeCount.value = null; return null }
        val resp = apiService.getVideoDetails("Bearer $token", videoId = videoId)
        prefsRepo.recordQuotaUsage(1)
        val video = if (resp.isSuccessful) resp.body()?.items?.firstOrNull() else null
        val viewers = video?.liveStreamingDetails?.concurrentViewers?.toIntOrNull()
        _liveConcurrentViewers.value = viewers
        val likes = video?.statistics?.likeCount?.toIntOrNull()
        val previousLikes = _liveLikeCount.value
        _liveLikeCount.value = likes
        if (likes != null && previousLikes != null && likes > previousLikes) {
            val increase = likes - previousLikes
            LiveStreamForegroundService.postChatOrMomentAlert(
                context = context,
                title = if (increase == 1) "Nova curtida na Live" else "$increase novas curtidas na Live",
                body = "Total de curtidas: $likes",
                notificationId = 5002001
            )
        }
        if (viewers != null) {
            val peak = maxOf(session.concurrentViewersPeak ?: 0, viewers)
            persistSession(session.copy(concurrentViewersPeak = peak))
        }
        return viewers
    }

    suspend fun sendChatMessageToYouTube(session: BroadcastSessionEntity, text: String): Result<Unit> {
        val clean = text.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Mensagem vazia"))
        // Resolve the chat ID on demand as a final safeguard for the floating
        // composer, including the first send immediately after the live starts.
        val resolvedSession = if (session.activeLiveChatId.isNullOrBlank()) {
            refreshActiveLiveChatId(session)
        } else session
        val chatId = resolvedSession.activeLiveChatId
            ?: return Result.failure(IllegalStateException("O chat do YouTube ainda está sendo preparado. Aguarde alguns segundos e tente novamente."))
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId)
            ?: return Result.failure(IllegalStateException("Autenticação OAuth do YouTube expirada ou ausente."))

        val req = InsertLiveChatMessageRequest(
            snippet = InsertLiveChatMessageSnippet(
                liveChatId = chatId,
                textMessageDetails = TextMessageDetails(messageText = clean)
            )
        )
        val resp = apiService.insertLiveChatMessage("Bearer $token", body = req)
        prefsRepo.recordQuotaUsage(50)
        return if (resp.isSuccessful) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Falha ao enviar (${resp.code()})"))
        }
    }

    /**
     * Known automated chat accounts stay visible in chat history, but are not
     * read aloud by the N LIVE assistant. This is deliberately limited to
     * exact account names to avoid suppressing ordinary human viewers.
     */
    private fun isAutomatedChatAccount(authorName: String): Boolean {
        val normalized = authorName.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
        return normalized in setOf(
            "streamelements",
            "nightbot",
            "moobot",
            "streamlabs",
            "wizebot",
            "fossabot",
            "botrix"
        )
    }

    suspend fun ingestChatMessage(
        messageId: String,
        sessionId: Long,
        originFormat: StreamFormat,
        authorName: String,
        authorChannelId: String = "",
        isOwner: Boolean = false,
        isModerator: Boolean = false,
        isSponsor: Boolean = false,
        text: String,
        youtubeModerationState: String? = null,
        youtubePublishedAt: String = ""
    ) {
        if (dao.messageExists(messageId)) return

        // Persist the incoming YouTube message before running moderation/AI analysis.
        // This makes it visible in the live HUD immediately instead of waiting for
        // potentially slow analysis of every message in the API batch.
        val pendingMessage = ChatMessageEntity(
            id = messageId,
            sessionId = sessionId,
            originFormat = originFormat.name,
            authorName = authorName,
            authorChannelId = authorChannelId,
            isOwner = isOwner,
            isModerator = isModerator,
            isSponsor = isSponsor,
            text = text,
            classification = MessageClassification.NORMAL.name,
            moderationStatus = ModerationStatus.HELD_UNVERIFIED.name,
            filterReason = "Análise em andamento",
            relevanceScore = 0.3f,
            safetyRiskScore = 0.0f,
            readByTts = false,
            youtubePublishedAt = youtubePublishedAt
        )
        val insertedRow = dao.insertMessageIfAbsent(pendingMessage)
        if (insertedRow <= 0L) return

        val prefs = prefsRepo.preferencesFlow.first()
        val analysis = try {
            aiAnalyzer.analyzeMessage(
                authorName = authorName,
                text = text,
                isOwner = isOwner,
                isModerator = isModerator,
                isSponsor = isSponsor,
                youtubeModerationState = youtubeModerationState,
                sensitivity = prefs.filterSensitivity,
                preAnalysisEnabled = prefs.filterPreAnalysisEnabled,
                blockUnverified = prefs.filterBlockUnverified,
                respectYouTubeHold = prefs.filterRespectYouTubeHold
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Keep the message visible even if analysis temporarily fails.
            AiAnalysisResult(
                classification = MessageClassification.NORMAL,
                moderationStatus = ModerationStatus.HELD_UNVERIFIED,
                relevanceScore = 0.3f,
                safetyRiskScore = 0.0f,
                reason = "Análise temporariamente indisponível"
            )
        }

        dao.updateMessageAnalysis(
            id = messageId,
            classification = analysis.classification.name,
            moderationStatus = analysis.moderationStatus.name,
            filterReason = analysis.reason,
            relevanceScore = analysis.relevanceScore,
            safetyRiskScore = analysis.safetyRiskScore
        )

        // Update session counters
        dao.getSessionById(sessionId)?.let { session ->
            val filteredInc = if (analysis.moderationStatus != ModerationStatus.APPROVED) 1 else 0
            persistSession(
                session.copy(
                    totalMessagesCount = session.totalMessagesCount + 1,
                    filteredMessagesCount = session.filteredMessagesCount + filteredInc
                )
            )
        }

        // Only approved messages may trigger TTS, notifications, or highlights
        if (analysis.moderationStatus == ModerationStatus.APPROVED) {
            // Read every message approved by moderation. Restricting TTS to
            // questions/highlights made ordinary viewers' comments appear to be ignored.
            val shouldSpeak = prefs.ttsEnabled && !isAutomatedChatAccount(authorName)

            if (shouldSpeak && dao.claimMessageForTts(messageId) > 0) {
                ttsManager.applyConfig(prefs.ttsRate, prefs.ttsPitch, prefs.ttsVolume, prefs.ttsVoiceName)
                ttsManager.enqueueMessage(
                    TtsQueueItem(
                        id = messageId,
                        author = authorName,
                        message = text,
                        originFormat = originFormat,
                        includeOriginPrefix = prefs.ttsReadOriginPrefix
                    )
                )
            }

            if (prefs.chatNotificationsEnabled &&
                (analysis.classification == MessageClassification.QUESTION || analysis.classification == MessageClassification.EVENT)
            ) {
                val originTitle = if (originFormat == StreamFormat.HORIZONTAL_16_9) {
                    "Live Horizontal • ${analysis.classification.label}"
                } else {
                    "Live Vertical • ${analysis.classification.label}"
                }
                LiveStreamForegroundService.postChatOrMomentAlert(
                    context = context,
                    title = originTitle,
                    body = "$authorName: $text",
                    notificationId = (messageId.hashCode() and 0x7FFF) + 5000
                )
            }

            if (prefs.autoHighlightDetection) {
                val trigger = aiAnalyzer.evaluateChatHighlightTrigger(analysis)
                if (trigger != null) {
                    recordHighlightMoment(
                        sessionId = sessionId,
                        title = text.take(48).ifBlank { trigger.label },
                        reason = trigger,
                        score = analysis.relevanceScore
                    )
                }
            }
        }
    }

    suspend fun approveHeldMessageForTts(message: ChatMessageEntity): Boolean {
        if (dao.approveMessageForTtsIfUnread(message.id) <= 0) return false
        val prefs = prefsRepo.preferencesFlow.first()
        val format = runCatching { StreamFormat.valueOf(message.originFormat) }.getOrDefault(StreamFormat.HORIZONTAL_16_9)
        ttsManager.applyConfig(prefs.ttsRate, prefs.ttsPitch, prefs.ttsVolume, prefs.ttsVoiceName)
        ttsManager.enqueueMessage(
            TtsQueueItem(
                id = message.id,
                author = message.authorName,
                message = message.text,
                originFormat = format,
                includeOriginPrefix = prefs.ttsReadOriginPrefix
            )
        )
        return true
    }

    suspend fun recordHighlightMoment(
        sessionId: Long,
        title: String,
        reason: MomentTriggerReason,
        score: Float = 0.85f,
        note: String = ""
    ): Long {
        val prefs = prefsRepo.preferencesFlow.first()
        val session = dao.getSessionById(sessionId)
        val offsetMs = if (session != null) {
            (System.currentTimeMillis() - session.startedAtMs).coerceAtLeast(0L)
        } else 0L

        val moment = HighlightMomentEntity(
            sessionId = sessionId,
            title = title,
            triggerReason = reason.name,
            sourceVideoPath = session?.localRecordingPath,
            sourceFormat = session?.format ?: StreamFormat.HORIZONTAL_16_9.name,
            momentOffsetMs = offsetMs,
            preContextMs = prefs.clipPreContextSec * 1000L,
            postContextMs = prefs.clipPostContextSec * 1000L,
            score = score,
            note = note
        )
        val id = dao.insertMoment(moment)
        if (session != null) {
            persistSession(session.copy(highlightsCount = session.highlightsCount + 1))
        }
        return id
    }

    suspend fun saveVideoClip(clip: VideoClipEntity): Long = dao.insertClip(clip)

    suspend fun queueClipForPublication(
        clip: VideoClipEntity,
        scheduledAtMs: Long?
    ): Long {
        val item = PublicationItemEntity(
            clipId = clip.id,
            title = clip.title,
            description = clip.description,
            hashtags = clip.hashtags,
            localVideoPath = clip.exportedFilePath,
            targetFormat = if (clip.convertToVertical916) StreamFormat.VERTICAL_9_16.name else StreamFormat.HORIZONTAL_16_9.name,
            scheduledAtMs = scheduledAtMs,
            status = if (clip.exportedFilePath != null) PublicationStatus.EXPORTED_LOCAL.name else PublicationStatus.PREPARED.name
        )
        return dao.insertPublication(item)
    }

    suspend fun uploadOrSchedulePublicationToYouTube(item: PublicationItemEntity): Result<PublicationItemEntity> {
        val path = item.localVideoPath
        if (path.isNullOrBlank() || !File(path).exists()) {
            return Result.failure(IllegalStateException("Exporte o corte em MP4 antes de enviar ao YouTube."))
        }
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId)
        if (token == null) {
            val queued = item.copy(
                status = PublicationStatus.QUEUED_AUTH.name,
                lastError = "Conecte sua conta YouTube via OAuth 2.0 nas Configurações para enviar.",
                updatedAtMs = System.currentTimeMillis()
            )
            dao.updatePublication(queued)
            return Result.failure(IllegalStateException(queued.lastError))
        }

        val quota = prefsRepo.quotaUsageFlow.first()
        if (quota.remainingUnits < 1600) {
            return Result.failure(IllegalStateException("Cota diária estimada insuficiente (restam ${quota.remainingUnits} unidades)."))
        }

        val publishAtIso = item.scheduledAtMs?.takeIf { it > System.currentTimeMillis() + 60_000L }?.let { ts ->
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.format(Date(ts))
        }

        val metadata = VideoUploadMetadata(
            snippet = VideoUploadSnippet(
                title = item.title.take(100),
                description = "${item.description}\n\n${item.hashtags}".trim(),
                tags = item.hashtags.split(" ").map { it.removePrefix("#").trim() }.filter { it.isNotBlank() }
            ),
            status = VideoUploadStatus(
                privacyStatus = if (publishAtIso != null) "private" else "public",
                publishAt = publishAtIso,
                selfDeclaredMadeForKids = false
            )
        )
        val metadataJson = moshi.adapter(VideoUploadMetadata::class.java).toJson(metadata)
        val metaBody = metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        val file = File(path)
        val videoPart = MultipartBody.Part.createFormData(
            "video",
            file.name,
            file.asRequestBody("video/mp4".toMediaType())
        )

        val resp = apiService.uploadVideo("Bearer $token", metadata = metaBody, video = videoPart)
        prefsRepo.recordQuotaUsage(1600, isUpload = true)

        return if (resp.isSuccessful && resp.body()?.id != null) {
            val newStatus = if (publishAtIso != null) PublicationStatus.SCHEDULED_YOUTUBE else PublicationStatus.PUBLISHED_YOUTUBE
            val done = item.copy(
                status = newStatus.name,
                youtubeVideoId = resp.body()!!.id,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.updatePublication(done)
            logEvent("PublishAPI", "INFO", "Vídeo enviado ao YouTube (${done.youtubeVideoId}) — ${newStatus.label}")
            Result.success(done)
        } else {
            val errMsg = "Erro YouTube (HTTP ${resp.code()})."
            val failed = item.copy(
                status = PublicationStatus.ERROR.name,
                lastError = errMsg,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.updatePublication(failed)
            Result.failure(IllegalStateException(errMsg))
        }
    }

    suspend fun deleteMoment(id: Long) = dao.deleteMoment(id)
    suspend fun deleteClip(id: Long) = dao.deleteClip(id)
    suspend fun deletePublication(id: Long) = dao.deletePublication(id)
    suspend fun clearLogs() = dao.clearLogs()

    suspend fun exportLocalBackupJson(): String {
        val sessions = dao.observeAllSessions().first()
        val moments = dao.observeAllMoments().first()
        val clips = dao.observeAllClips().first()
        val pubs = dao.observeAllPublications().first()
        val root = JSONObject().apply {
            put("app", "LivePulse Studio")
            put("exportedAtMs", System.currentTimeMillis())
            put("sessionsCount", sessions.size)
            put("momentsCount", moments.size)
            put("clipsCount", clips.size)
            put("publications", JSONArray().apply {
                pubs.forEach { p ->
                    put(JSONObject().apply {
                        put("title", p.title)
                        put("status", p.status)
                        put("hashtags", p.hashtags)
                    })
                }
            })
        }
        return root.toString(2)
    }

    private suspend fun uploadThumbnailIfPossible(token: String, videoId: String, uri: Uri) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            val body = bytes.toRequestBody("image/jpeg".toMediaType())
            apiService.setThumbnail("Bearer $token", videoId, body)
            prefsRepo.recordQuotaUsage(50)
        }
    }

    private fun iso8601UtcNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(System.currentTimeMillis() + 5000L))
    }
}