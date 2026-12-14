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
import com.example.service.LiveStreamForegroundService
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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

        if (!bResp.isSuccessful || bResp.body()?.id == null) {
            val errBody = bResp.errorBody()?.string().orEmpty()
            logEvent("YouTubeAPI", "ERROR", "Falha ao criar liveBroadcast (${bResp.code()}): $errBody")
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
        val boundResp = if (stream?.id != null) {
            prefsRepo.recordQuotaUsage(1)
            apiService.bindBroadcastToStream("Bearer $token", broadcastId = broadcast.id!!, streamId = stream.id).body()
        } else null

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
        val id = dao.insertSession(saved)
        logEvent("YouTubeAPI", "INFO", "Transmissão YouTube criada: ${broadcast.id} (${format.shortLabel})")
        return saved.copy(id = id)
    }

    suspend fun transitionYouTubeBroadcast(session: BroadcastSessionEntity, targetState: StreamLifecycleState) {
        val updated = session.copy(
            lifecycleState = targetState.name,
            endedAtMs = if (targetState == StreamLifecycleState.ENDED) System.currentTimeMillis() else session.endedAtMs,
            durationSeconds = if (targetState == StreamLifecycleState.ENDED) {
                ((System.currentTimeMillis() - session.startedAtMs) / 1000L).coerceAtLeast(0L)
            } else session.durationSeconds
        )
        dao.updateSession(updated)

        val ytId = session.youtubeBroadcastId ?: return
        val ytStatus = when (targetState) {
            StreamLifecycleState.TESTING -> "testing"
            StreamLifecycleState.LIVE -> "live"
            StreamLifecycleState.ENDED -> "complete"
            else -> return
        }
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId) ?: return
        runCatching {
            apiService.transitionBroadcast("Bearer $token", ytStatus, ytId)
            prefsRepo.recordQuotaUsage(1)
        }.onFailure {
            logEvent("YouTubeAPI", "WARN", "Não foi possível transicionar $ytId para $ytStatus: ${it.localizedMessage}")
        }
    }

    suspend fun updateSession(session: BroadcastSessionEntity) {
        dao.updateSession(session)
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
        body.items.forEach { item ->
            val snippet = item.snippet
            val type = snippet?.type.orEmpty()
            val author = item.authorDetails?.displayName ?: "YouTube"
            val eventTitle = when (type) {
                "superChatEvent" -> "Super Chat"
                "superStickerEvent" -> "Super Sticker"
                "newSponsorEvent" -> "Novo membro"
                "memberMilestoneChatEvent" -> "Marco de membro"
                "membershipGiftingEvent" -> "Membros presenteados"
                "giftMembershipReceivedEvent" -> "Presente de membro recebido"
                "pollStartedEvent" -> "Enquete iniciada"
                "pollUpdatedEvent" -> "Enquete atualizada"
                "pollEndedEvent" -> "Enquete encerrada"
                "messageDeletedEvent" -> "Mensagem removida"
                "messageRetractedEvent" -> "Mensagem retirada"
                "userBannedEvent" -> "Moderação do chat"
                "chatEndedEvent" -> "Chat encerrado"
                "sponsorOnlyModeStartedEvent" -> "Modo somente membros ativado"
                "sponsorOnlyModeEndedEvent" -> "Modo somente membros desativado"
                "messagePurchaseAnnouncementEvent" -> "Compra anunciada"
                "fanFundingEvent" -> "Apoio recebido"
                else -> type
                    .removeSuffix("Event")
                    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                    .replaceFirstChar { it.uppercase() }
                    .ifBlank { "Evento do YouTube" }
            }
            val detailText = when (type) {
                "superChatEvent" -> listOfNotNull(
                    snippet?.superChatDetails?.amountDisplayString,
                    snippet?.superChatDetails?.userComment
                ).joinToString(" — ")
                "superStickerEvent" -> listOfNotNull(
                    snippet?.superStickerDetails?.amountDisplayString,
                    snippet?.superStickerDetails?.superStickerMetadata?.altText
                ).joinToString(" — ")
                "newSponsorEvent" -> snippet?.newSponsorDetails?.memberLevelName?.let { "Nível: $it" }.orEmpty()
                "memberMilestoneChatEvent" -> listOfNotNull(
                    snippet?.memberMilestoneChatDetails?.memberMonth?.let { "$it meses como membro" },
                    snippet?.memberMilestoneChatDetails?.memberLevelName,
                    snippet?.memberMilestoneChatDetails?.userComment
                ).joinToString(" — ")
                "membershipGiftingEvent" -> listOfNotNull(
                    snippet?.membershipGiftingDetails?.giftMembershipsCount?.let { "$it presente(s)" },
                    snippet?.membershipGiftingDetails?.giftMembershipsLevelName
                ).joinToString(" — ")
                "giftMembershipReceivedEvent" -> snippet?.giftMembershipReceivedDetails?.memberLevelName?.let { "Nível: $it" }.orEmpty()
                "pollStartedEvent", "pollUpdatedEvent", "pollEndedEvent" ->
                    snippet?.pollDetails?.metadata?.questionText.orEmpty()
                "userBannedEvent" -> snippet?.userBannedDetails?.bannedUserDetails?.displayName?.let { "Usuário: $it" }.orEmpty()
                else -> ""
            }
            val text = snippet?.displayMessage
                ?.takeIf { it.isNotBlank() }
                ?: snippet?.textMessageDetails?.messageText
                    ?.takeIf { it.isNotBlank() }
                ?: detailText.takeIf { it.isNotBlank() }
                ?: if (type == "textMessageEvent") "" else eventTitle
            val isYouTubeEvent = type.isNotBlank() && type != "textMessageEvent" && type != "tombstone"
            val alreadyReceived = dao.messageExists(item.id)
            if (text.isNotBlank()) {
                ingestChatMessage(
                    messageId = item.id,
                    sessionId = session.id,
                    originFormat = format,
                    authorName = author,
                    authorChannelId = item.authorDetails?.channelId.orEmpty(),
                    isOwner = item.authorDetails?.isChatOwner == true,
                    isModerator = item.authorDetails?.isChatModerator == true,
                    isSponsor = item.authorDetails?.isChatSponsor == true,
                    text = if (isYouTubeEvent) "[$eventTitle] $text" else text,
                    youtubeModerationState = null,
                    youtubePublishedAt = snippet?.publishedAt.orEmpty()
                )
            }
            if (isYouTubeEvent && !alreadyReceived) {
                LiveStreamForegroundService.postChatOrMomentAlert(
                    context = context,
                    title = eventTitle,
                    body = if (text.isBlank()) author else "$author: $text",
                    notificationId = (item.id.hashCode() and 0x7FFF) + 8000
                )
            }
        }

        val nextDelay = (body.pollingIntervalMillis ?: 5000L).coerceAtLeast(3000L)
        return body.nextPageToken to nextDelay
    }

    suspend fun fetchLiveConcurrentViewers(session: BroadcastSessionEntity): Int? {
        val videoId = session.youtubeBroadcastId ?: return null
        val prefs = prefsRepo.preferencesFlow.first()
        val token = oauthManager.getValidAccessToken(prefs.youtubeOAuthClientId) ?: return null
        val resp = apiService.getVideoDetails("Bearer $token", videoId = videoId)
        prefsRepo.recordQuotaUsage(1)
        val viewers = resp.body()?.items?.firstOrNull()?.liveStreamingDetails?.concurrentViewers?.toIntOrNull()
        if (viewers != null) {
            val peak = maxOf(session.concurrentViewersPeak ?: 0, viewers)
            dao.updateSession(session.copy(concurrentViewersPeak = peak))
        }
        return viewers
    }

    suspend fun sendChatMessageToYouTube(session: BroadcastSessionEntity, text: String): Result<Unit> {
        val clean = text.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Mensagem vazia"))
        val chatId = session.activeLiveChatId
            ?: return Result.failure(IllegalStateException("Transmissão sem activeLiveChatId conectado ao YouTube."))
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
        val prefs = prefsRepo.preferencesFlow.first()

        val analysis = aiAnalyzer.analyzeMessage(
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

        val entity = ChatMessageEntity(
            id = messageId,
            sessionId = sessionId,
            originFormat = originFormat.name,
            authorName = authorName,
            authorChannelId = authorChannelId,
            isOwner = isOwner,
            isModerator = isModerator,
            isSponsor = isSponsor,
            text = text,
            classification = analysis.classification.name,
            moderationStatus = analysis.moderationStatus.name,
            filterReason = analysis.reason,
            relevanceScore = analysis.relevanceScore,
            safetyRiskScore = analysis.safetyRiskScore,
            readByTts = false,
            youtubePublishedAt = youtubePublishedAt
        )
        val insertedRow = dao.insertMessageIfAbsent(entity)
        if (insertedRow <= 0L) return

        // Update session counters
        dao.getSessionById(sessionId)?.let { session ->
            val filteredInc = if (analysis.moderationStatus != ModerationStatus.APPROVED) 1 else 0
            dao.updateSession(
                session.copy(
                    totalMessagesCount = session.totalMessagesCount + 1,
                    filteredMessagesCount = session.filteredMessagesCount + filteredInc
                )
            )
        }

        // Only approved messages may trigger TTS, notifications, or highlights
        if (analysis.moderationStatus == ModerationStatus.APPROVED) {
            val shouldSpeak = prefs.ttsEnabled && (
                !prefs.ttsOnlyImportantAndQuestions ||
                    analysis.classification == MessageClassification.QUESTION ||
                    analysis.classification == MessageClassification.IMPORTANT ||
                    analysis.classification == MessageClassification.EVENT ||
                    analysis.classification == MessageClassification.REACTION
                )

            if (shouldSpeak) {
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
                dao.markMessageReadByTts(messageId)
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

    suspend fun approveHeldMessageForTts(message: ChatMessageEntity) {
        dao.updateMessageModeration(message.id, ModerationStatus.APPROVED.name, true)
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
            dao.updateSession(session.copy(highlightsCount = session.highlightsCount + 1))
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
            val errMsg = "Erro YouTube (${resp.code()}): ${resp.errorBody()?.string().orEmpty()}"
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
