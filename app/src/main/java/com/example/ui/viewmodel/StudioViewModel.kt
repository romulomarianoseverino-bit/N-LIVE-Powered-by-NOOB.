package com.example.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.provider.OpenableColumns
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LivePulseApplication
import com.google.firebase.auth.FirebaseUser
import com.example.data.local.BroadcastSessionEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.HighlightMomentEntity
import com.example.data.local.PublicationItemEntity
import com.example.data.local.StudioPreferences
import com.example.data.local.SystemLogEntity
import com.example.data.local.VideoClipEntity
import com.example.domain.model.AudioControlMode
import com.example.domain.model.HardwareTelemetry
import com.example.domain.model.MomentTriggerReason
import com.example.domain.model.QuotaUsageState
import com.example.domain.model.StreamFormat
import com.example.domain.model.StreamLifecycleState
import com.example.domain.model.YouTubeAccountState
import com.example.engine.AiCapabilityReport
import com.example.engine.AudioEngineState
import com.example.engine.GeneratedMetadataSuggestion
import com.example.media.ClipExportState
import com.example.media.LiveStreamEngine
import com.example.diagnostics.StartupFailureRecorder
import com.example.media.LiveStreamTransportState
import com.example.service.LiveStreamForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

enum class ChatFilterOption(val label: String) {
    COMBINED("Combinado"),
    HORIZONTAL_ONLY("Live Horizontal 16:9"),
    VERTICAL_ONLY("Live Vertical 9:16"),
    QUESTIONS_ONLY("Perguntas"),
    EVENTS_ONLY("Eventos & Destaques")
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LivePulseApplication
    private val repo = app.repository
    val audioEngine = app.audioEngine
    val liveStreamEngine = app.liveStreamEngine
    val media3Processor = app.media3ClipProcessor
    val ttsManager = app.ttsManager

    val sessions: StateFlow<List<BroadcastSessionEntity>> = repo.sessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val approvedMessages: StateFlow<List<ChatMessageEntity>> = repo.approvedMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val heldMessages: StateFlow<List<ChatMessageEntity>> = repo.heldMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val moments: StateFlow<List<HighlightMomentEntity>> = repo.momentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clips: StateFlow<List<VideoClipEntity>> = repo.clipsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val publications: StateFlow<List<PublicationItemEntity>> = repo.publicationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logs: StateFlow<List<SystemLogEntity>> = repo.logsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<StudioPreferences> = repo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioPreferences())

    val quotaState: StateFlow<QuotaUsageState> = repo.quotaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QuotaUsageState())

    val accountState: StateFlow<YouTubeAccountState> = repo.accountState

    private val _firebaseUser = MutableStateFlow(app.firebaseGoogleAuthManager.currentUser)
    val firebaseUser: StateFlow<FirebaseUser?> = _firebaseUser.asStateFlow()

    val telemetry: StateFlow<HardwareTelemetry> = app.telemetryMonitor.observeTelemetry(3500L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), app.telemetryMonitor.readSnapshot())

    val audioState: StateFlow<AudioEngineState> = audioEngine.state
    val streamTransportState: StateFlow<LiveStreamTransportState> = liveStreamEngine.state
    val exportState: StateFlow<ClipExportState> = media3Processor.exportState
    val isTtsSpeaking: StateFlow<Boolean> = ttsManager.isSpeaking
    val availableTtsVoices = ttsManager.availableVoices
    val ttsQueueSize: StateFlow<Int> = ttsManager.queueSize

    private val _selectedFormat = MutableStateFlow(StreamFormat.HORIZONTAL_16_9)
    val selectedFormat: StateFlow<StreamFormat> = _selectedFormat.asStateFlow()

    private val _activeSession = MutableStateFlow<BroadcastSessionEntity?>(null)
    val activeSession: StateFlow<BroadcastSessionEntity?> = _activeSession.asStateFlow()

    private val _chatFilter = MutableStateFlow(ChatFilterOption.COMBINED)
    val chatFilter: StateFlow<ChatFilterOption> = _chatFilter.asStateFlow()

    private val _liveViewersCount = MutableStateFlow<Int?>(null)
    val liveViewersCount: StateFlow<Int?> = _liveViewersCount.asStateFlow()

    private val _topTopics = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val topTopics: StateFlow<List<Pair<String, Int>>> = _topTopics.asStateFlow()

    private val _aiCapability = MutableStateFlow(
        repo.aiAnalyzer.probeDeviceCapability(app, StudioPreferences().aiExecutionMode)
    )
    val aiCapability: StateFlow<AiCapabilityReport> = _aiCapability.asStateFlow()

    private val _feedbackBanner = MutableStateFlow<String?>(null)
    val feedbackBanner: StateFlow<String?> = _feedbackBanner.asStateFlow()

    private var chatPollingJob: Job? = null
    private var startRequestInProgress = false

    init {
        liveStreamEngine.onMicrophoneLevel = { rms -> audioEngine.updateLiveMicrophoneLevel(rms) }
        // TTS comments are voice output too: lower the studio music while the voice is speaking.
        viewModelScope.launch {
            ttsManager.isSpeaking.collect { speaking ->
                audioEngine.setExternalSpeechActive(speaking)
            }
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                audioEngine.updatePreferences(
                    mode = prefs.audioMode,
                    micGain = prefs.micVolume,
                    musicTargetGain = prefs.musicVolume,
                    duckingFloor = prefs.duckingFloor,
                    vadSensitivity = prefs.vadSensitivity
                )
                liveStreamEngine.updateAudioMix(prefs.micVolume)
                ttsManager.applyConfig(prefs.ttsRate, prefs.ttsPitch, prefs.ttsVolume, prefs.ttsVoiceName)
                _aiCapability.value = repo.aiAnalyzer.probeDeviceCapability(app, prefs.aiExecutionMode)
            }
        }

        liveStreamEngine.onStreamConnected = {
            Log.i(DIAGNOSTIC_TAG, "ViewModel received stream-connected callback")
            viewModelScope.launch {
                val current = _activeSession.value ?: return@launch
                if (current.lifecycleState != StreamLifecycleState.PREPARING.name) return@launch

                val liveSession = current.copy(
                    localRecordingPath = liveStreamEngine.state.value.localRecordingPath,
                    lifecycleState = StreamLifecycleState.LIVE.name
                )
                val transitionResult = repo.transitionYouTubeBroadcast(liveSession, StreamLifecycleState.LIVE)
                _activeSession.value = liveSession
                startYouTubeChatPolling(liveSession)
                transitionResult.fold(
                    onSuccess = {
                        postFeedback("Conexão confirmada: transmissão ao vivo no YouTube.")
                    },
                    onFailure = { error ->
                        postFeedback(
                            "O envio RTMP foi conectado, mas o YouTube não confirmou a mudança para ao vivo: ${error.localizedMessage ?: "verifique o YouTube Studio"}."
                        )
                    }
                )
            }
        }

        liveStreamEngine.onStreamDisconnected = { reason ->
            audioEngine.setLiveCaptureActive(false)
            Log.w(DIAGNOSTIC_TAG, "ViewModel received stream-disconnected callback reason=${reason ?: "null"} lifecycle=${_activeSession.value?.lifecycleState}")
            viewModelScope.launch {
                val current = _activeSession.value ?: return@launch
                if (current.lifecycleState != StreamLifecycleState.PREPARING.name &&
                    current.lifecycleState != StreamLifecycleState.LIVE.name
                ) return@launch

                chatPollingJob?.cancel()
                chatPollingJob = null

                if (reason == LiveStreamEngine.NOTIFICATION_STOP_REASON ||
                    reason == LiveStreamEngine.SCREEN_CAPTURE_STOP_REASON
                ) {
                    val endedSession = current.copy(lifecycleState = StreamLifecycleState.ENDED.name)
                    val transitionResult = if (current.lifecycleState == StreamLifecycleState.LIVE.name) {
                        repo.transitionYouTubeBroadcast(endedSession, StreamLifecycleState.ENDED)
                    } else {
                        repo.updateSession(endedSession)
                        Result.success(Unit)
                    }
                    _activeSession.value = endedSession
                    transitionResult.fold(
                        onSuccess = {
                            if (reason == LiveStreamEngine.SCREEN_CAPTURE_STOP_REASON) {
                                LiveStreamForegroundService.stop(app)
                                postFeedback("A captura de tela foi interrompida pelo sistema ou por você; a transmissão foi encerrada.")
                            } else {
                                postFeedback("Transmissão encerrada pela notificação.")
                            }
                        },
                        onFailure = { error ->
                            postFeedback(
                                "A transmissão local foi interrompida pela notificação, mas o YouTube não confirmou o encerramento: ${error.localizedMessage ?: "verifique o YouTube Studio"}."
                            )
                        }
                    )
                } else {
                    val failedSession = current.copy(lifecycleState = StreamLifecycleState.ERROR.name)
                    repo.updateSession(failedSession)
                    _activeSession.value = failedSession
                    LiveStreamForegroundService.stop(app)
                    postFeedback(
                        reason?.let { "Transmissão desconectada: $it" }
                            ?: "A conexão com o servidor de transmissão foi encerrada."
                    )
                }
            }
        }

        audioEngine.onVoicePeakDetected = { peak ->
            val current = _activeSession.value
            if (current != null && current.lifecycleState == StreamLifecycleState.LIVE.name && preferences.value.autoHighlightDetection) {
                viewModelScope.launch {
                    repo.recordHighlightMoment(
                        sessionId = current.id,
                        title = "Pico de voz (${(peak * 100).toInt()}%)",
                        reason = MomentTriggerReason.VOICE_PEAK,
                        score = peak
                    )
                }
            }
        }
    }

    fun previewTtsVoice() { ttsManager.speakPreview() }

    fun selectFormat(format: StreamFormat) {
        val lifecycle = _activeSession.value?.lifecycleState
        if (lifecycle == StreamLifecycleState.LIVE.name ||
            lifecycle == StreamLifecycleState.PREPARING.name ||
            startRequestInProgress
        ) {
            postFeedback("Aguarde a conexão ou encerre a transmissão antes de trocar o formato.")
            return
        }
        _selectedFormat.value = format
        liveStreamEngine.startPreviewIfPossible(format)
    }

    fun startOrPrepareBroadcast(
        title: String,
        description: String,
        categoryId: String,
        privacyStatus: String,
        thumbnailUri: String?,
        screenCaptureResultCode: Int,
        screenCaptureData: Intent
    ) {
        if (screenCaptureResultCode != android.app.Activity.RESULT_OK) {
            postFeedback("A autorização para compartilhar a tela não foi concedida.")
            return
        }

        val lifecycle = _activeSession.value?.lifecycleState
        if (startRequestInProgress ||
            lifecycle == StreamLifecycleState.PREPARING.name ||
            lifecycle == StreamLifecycleState.LIVE.name
        ) {
            postFeedback("Já existe uma transmissão em preparação ou ativa.")
            return
        }

        StartupFailureRecorder.beginIfInactive("broadcast_start")
        StartupFailureRecorder.stage("viewmodel_broadcast_start_requested")
        startRequestInProgress = true
        viewModelScope.launch {
            try {
                val format = _selectedFormat.value

                // Android 14+ restricts microphone foreground services to a visible app
                // while the microphone permission is in-use. Start the capture service
                // immediately from the user's screen-capture consent flow, before any
                // repository/network suspension can leave the activity in the background.
                StartupFailureRecorder.stage("broadcast_foreground_service_start_before_repository")
                val foregroundReady = LiveStreamForegroundService.start(
                    app,
                    "Preparando transmissão N LIVE",
                    format.shortLabel,
                    screenCapture = true
                ).await()
                StartupFailureRecorder.stage("broadcast_foreground_service_result=$foregroundReady")
                check(foregroundReady) {
                    "O Android recusou o serviço de captura. Verifique a permissão de microfone e tente novamente com o N LIVE aberto."
                }

                val created = repo.createLocalOrYouTubeBroadcast(
                    format = format,
                    title = title,
                    description = description,
                    categoryId = categoryId,
                    privacyStatus = privacyStatus,
                    thumbnailUri = thumbnailUri
                )
                if (created.lifecycleState == StreamLifecycleState.ERROR.name) {
                    LiveStreamForegroundService.stop(app)
                    StartupFailureRecorder.finish("broadcast_session_creation_failed")
                    _activeSession.value = created
                    postFeedback("O YouTube não conseguiu preparar a transmissão. Nenhuma live foi iniciada; consulte os registros de diagnóstico.")
                    return@launch
                }

                val preparingSession = created.copy(lifecycleState = StreamLifecycleState.PREPARING.name)
                _activeSession.value = preparingSession
                repo.updateSession(preparingSession)

                Log.i(DIAGNOSTIC_TAG, "Preparing live service sessionId=${created.id} format=${format.shortLabel} hasIngestUrl=${!created.ingestUrl.isNullOrBlank()}")
                StartupFailureRecorder.stage("broadcast_session_created")
                StartupFailureRecorder.stage("broadcast_foreground_service_already_active")

                val prefs = preferences.value
                liveStreamEngine.updateAudioMix(prefs.micVolume)
                val ingestUrl = created.ingestUrl

                if (!ingestUrl.isNullOrBlank()) {
                    audioEngine.setLiveCaptureActive(true)
                    Log.i(DIAGNOSTIC_TAG, "Starting RTMP engine sessionId=${created.id}")
                    val started = liveStreamEngine.startScreenCaptureAndOptionalRecord(
                        rtmpUrl = ingestUrl,
                        format = format,
                        bitrateKbps = prefs.videoBitrateKbps,
                        recordLocally = prefs.localRecordingEnabled,
                        sessionId = created.id,
                        resultCode = screenCaptureResultCode,
                        resultData = screenCaptureData
                    )
                    val localRecPath = liveStreamEngine.state.value.localRecordingPath
                    if (started) {
                        val currentSession = _activeSession.value
                        if (currentSession?.lifecycleState == StreamLifecycleState.PREPARING.name) {
                            val connectingSession = currentSession.copy(localRecordingPath = localRecPath)
                            repo.updateSession(connectingSession)
                            _activeSession.value = connectingSession
                        }
                        postFeedback("Solicitação enviada. Aguardando confirmação da conexão com o YouTube...")
                    } else {
                        audioEngine.setLiveCaptureActive(false)
                        Log.e(DIAGNOSTIC_TAG, "RTMP engine rejected start sessionId=${created.id} message=${liveStreamEngine.state.value.connectionMessage}")
                        val failedSession = preparingSession.copy(lifecycleState = StreamLifecycleState.ERROR.name)
                        repo.updateSession(failedSession)
                        _activeSession.value = failedSession
                        LiveStreamForegroundService.stop(app)
                        postFeedback(liveStreamEngine.state.value.connectionMessage)
                    }
                } else {
                    // Local studio capture mode when YouTube OAuth isn't connected yet
                    val localRecPath = if (prefs.localRecordingEnabled) {
                        liveStreamEngine.startLocalRecordingOnly(format, created.id)
                    } else null
                    val liveLocal = created.copy(
                        localRecordingPath = localRecPath,
                        lifecycleState = StreamLifecycleState.LIVE.name
                    )
                    repo.updateSession(liveLocal)
                    _activeSession.value = liveLocal
                    postFeedback("Sessão local ${format.shortLabel} ativa (conecte OAuth YouTube nas Configurações para transmitir ao vivo).")
                    StartupFailureRecorder.finish("local_studio_session_started")
                }
            } catch (error: Exception) {
                StartupFailureRecorder.recordException("VIEWMODEL_BROADCAST_EXCEPTION", "Falha no fluxo de início da live", error)
                StartupFailureRecorder.finish("broadcast_start_failed")
                audioEngine.setLiveCaptureActive(false)
                val current = _activeSession.value
                if (current?.lifecycleState == StreamLifecycleState.PREPARING.name) {
                    val failedSession = current.copy(lifecycleState = StreamLifecycleState.ERROR.name)
                    runCatching { repo.updateSession(failedSession) }
                    _activeSession.value = failedSession
                }
                LiveStreamForegroundService.stop(app)
                postFeedback("Não foi possível preparar a transmissão: ${error.localizedMessage ?: "erro inesperado"}.")
            } finally {
                startRequestInProgress = false
            }
        }
    }

    fun startScreenRecording(resultCode: Int, screenCaptureData: Intent) {
        if (resultCode != android.app.Activity.RESULT_OK) {
            postFeedback("A autorização para gravar a tela não foi concedida.")
            return
        }
        if (startRequestInProgress || _activeSession.value?.lifecycleState == StreamLifecycleState.PREPARING.name ||
            _activeSession.value?.lifecycleState == StreamLifecycleState.LIVE.name || liveStreamEngine.state.value.isRecordingLocal || liveStreamEngine.state.value.isScreenRecordingArmed) {
            postFeedback("Encerre a transmissão ou gravação atual antes de iniciar outra captura.")
            return
        }
        StartupFailureRecorder.beginIfInactive("screen_recording")
        StartupFailureRecorder.stage("viewmodel_screen_recording_requested")
        startRequestInProgress = true
        viewModelScope.launch {
            try {
                val format = _selectedFormat.value
                val foregroundReady = LiveStreamForegroundService.start(app, "Gravação de tela do N LIVE", format.shortLabel, screenCapture = true).await()
                StartupFailureRecorder.stage("recording_foreground_service_result=$foregroundReady")
                check(foregroundReady) { "O Android não permitiu iniciar o serviço de gravação em primeiro plano." }
                liveStreamEngine.updateAudioMix(preferences.value.micVolume)
                val prepared = liveStreamEngine.prepareScreenRecordingOnly(
                    format = format,
                    sessionId = System.currentTimeMillis(),
                    resultCode = resultCode,
                    resultData = screenCaptureData
                )
                check(prepared) { liveStreamEngine.state.value.connectionMessage }
                postFeedback("Captura preparada. A bolinha está pronta. Toque no botão central para iniciar a contagem 3, 2, 1 e começar a gravar.")
            } catch (error: Exception) {
                StartupFailureRecorder.recordException("VIEWMODEL_SCREEN_RECORDING_EXCEPTION", "Falha no fluxo de início da gravação", error)
                StartupFailureRecorder.finish("screen_recording_failed")
                audioEngine.setLiveCaptureActive(false)
                LiveStreamForegroundService.stop(app)
                postFeedback("Não foi possível iniciar a gravação: ${error.localizedMessage ?: "erro inesperado"}.")
            } finally {
                startRequestInProgress = false
            }
        }
    }

    fun stopScreenRecording() {
        val current = liveStreamEngine.state.value
        if (current.isScreenRecordingArmed && !current.isRecordingLocal) {
            liveStreamEngine.cancelPreparedScreenRecordingOnly()
            audioEngine.setLiveCaptureActive(false)
            LiveStreamForegroundService.stop(app)
            postFeedback("Preparação cancelada. Nenhuma gravação foi iniciada.")
            return
        }
        val savedPath = liveStreamEngine.stopScreenRecordingOnly()
        audioEngine.setLiveCaptureActive(false)
        LiveStreamForegroundService.stop(app)
        if (!savedPath.isNullOrBlank()) postFeedback("Gravação finalizada e salva na galeria: Movies/N LIVE.")
        else postFeedback("A gravação foi encerrada, mas não foi possível confirmar o salvamento na galeria. Verifique os arquivos do N LIVE.")
    }
    fun pauseLive() {
        val paused = liveStreamEngine.pauseLive()
        postFeedback(
            if (paused) "Live mantida conectada. O vídeo enviado foi ocultado e o áudio foi silenciado."
            else "Não foi possível pausar a transmissão neste momento."
        )
    }

    fun resumeLive() {
        val resumed = liveStreamEngine.resumeLive()
        postFeedback(
            if (resumed) "Captura do jogo e áudio retomados."
            else "Não foi possível retomar a captura neste momento."
        )
    }

    fun endActiveBroadcast() {
        viewModelScope.launch {
            chatPollingJob?.cancel()
            chatPollingJob = null

            val current = _activeSession.value
            val transitionResult = if (current != null) {
                val endedSession = current.copy(lifecycleState = StreamLifecycleState.ENDED.name)
                _activeSession.value = endedSession
                runCatching {
                    repo.transitionYouTubeBroadcast(endedSession, StreamLifecycleState.ENDED)
                }.getOrElse { error ->
                    Result.failure(error)
                }
            } else {
                Result.success(Unit)
            }

            // Always stop local capture/RTMP even if YouTube rejects the remote transition.
            liveStreamEngine.stopAll()
            audioEngine.setLiveCaptureActive(false)
            LiveStreamForegroundService.stop(app)

            transitionResult.fold(
                onSuccess = {
                    val message = if (current?.youtubeBroadcastId.isNullOrBlank()) {
                        "Sessão local encerrada e salva no histórico."
                    } else {
                        "Transmissão encerrada no YouTube e salva no histórico."
                    }
                    postFeedback(message)
                },
                onFailure = { error ->
                    postFeedback(
                        "A transmissão local foi interrompida, mas o YouTube não confirmou o encerramento: ${error.localizedMessage ?: "erro desconhecido"}. Verifique o YouTube Studio."
                    )
                }
            )
        }
    }

    fun markCurrentMoment(customTitle: String = "Momento marcado ao vivo") {
        viewModelScope.launch {
            val sessionId = _activeSession.value?.id ?: sessions.value.firstOrNull()?.id ?: 0L
            repo.recordHighlightMoment(
                sessionId = sessionId,
                title = customTitle,
                reason = MomentTriggerReason.MANUAL_MARK,
                score = 1.0f
            )
            postFeedback("Momento registrado com contexto de -${preferences.value.clipPreContextSec}s/+${preferences.value.clipPostContextSec}s.")
        }
    }

    fun setChatFilter(option: ChatFilterOption) {
        _chatFilter.value = option
    }

    fun analyzeAndIngestCustomChatMessage(
        author: String,
        text: String,
        originFormat: StreamFormat,
        youtubeModerationState: String? = null
    ) {
        viewModelScope.launch {
            val sessionId = _activeSession.value?.id ?: sessions.value.firstOrNull()?.id ?: 1L
            repo.ingestChatMessage(
                messageId = "local_${UUID.randomUUID()}",
                sessionId = sessionId,
                originFormat = originFormat,
                authorName = author.ifBlank { "Espectador" },
                text = text,
                youtubeModerationState = youtubeModerationState
            )
            _topTopics.value = try {
                    repo.aiAnalyzer.getTopRecurringTopics(5)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(DIAGNOSTIC_TAG, "Unable to refresh live topics", error)
                    _topTopics.value
                }
        }
    }

    fun sendChatReply(text: String) {
        viewModelScope.launch {
            val active = _activeSession.value
            if (active == null || active.activeLiveChatId.isNullOrBlank()) {
                postFeedback("Nenhuma transmissão YouTube com chat ativo conectada.")
                return@launch
            }
            val result = repo.sendChatMessageToYouTube(active, text)
            if (result.isSuccess) {
                postFeedback("Mensagem enviada ao chat do YouTube.")
            } else {
                postFeedback(result.exceptionOrNull()?.localizedMessage ?: "Erro ao enviar mensagem")
            }
        }
    }

    fun approveHeldMessage(message: ChatMessageEntity) {
        viewModelScope.launch {
            val queued = repo.approveHeldMessageForTts(message)
            postFeedback(
                if (queued) "Mensagem liberada manualmente e enviada para leitura."
                else "Essa mensagem já foi liberada ou enviada para leitura por voz."
            )
        }
    }

    fun generateBroadcastSuggestion(title: String, categoryName: String): GeneratedMetadataSuggestion {
        return repo.aiAnalyzer.generateBroadcastMetadata(
            format = _selectedFormat.value,
            currentTitle = title,
            categoryName = categoryName,
            recentMessages = approvedMessages.value
        )
    }

    fun generateClipSuggestion(moment: HighlightMomentEntity, vertical916: Boolean): GeneratedMetadataSuggestion {
        val reason = runCatching { MomentTriggerReason.valueOf(moment.triggerReason) }
            .getOrDefault(MomentTriggerReason.MANUAL_MARK)
        return repo.aiAnalyzer.generateClipMetadata(moment.title, reason, vertical916)
    }

    fun setAudioMode(mode: AudioControlMode) {
        audioEngine.setMode(mode)
        viewModelScope.launch {
            repo.updatePreferences { it.copy(audioMode = mode) }
        }
    }

    fun loadLocalMusicTrack(uri: Uri) {
        val name = resolveDisplayName(uri) ?: "Faixa de áudio selecionada"
        audioEngine.loadMusicTrack(uri, name)
    }

    fun exportAndSaveClip(
        sourceUri: Uri,
        momentId: Long?,
        sessionId: Long?,
        startMs: Long,
        endMs: Long,
        vertical916: Boolean,
        subtitleText: String,
        title: String,
        description: String,
        hashtags: String,
        scheduleTimestampMs: Long?
    ) {
        viewModelScope.launch {
            val safeFileName = "LivePulse_${System.currentTimeMillis()}"
            val result = media3Processor.exportClip(
                sourceUri = sourceUri,
                startMs = startMs,
                endMs = endMs,
                convertToVertical916 = vertical916,
                subtitleText = subtitleText,
                outputFileName = safeFileName
            )
            if (result.isSuccess) {
                val (localPath, mediaStoreUri) = result.getOrThrow()
                val clip = VideoClipEntity(
                    momentId = momentId,
                    sessionId = sessionId,
                    title = title,
                    description = description,
                    hashtags = hashtags,
                    subtitleText = subtitleText,
                    sourceUri = sourceUri.toString(),
                    exportedFilePath = localPath,
                    mediaStoreUri = mediaStoreUri,
                    startMs = startMs,
                    endMs = endMs,
                    convertToVertical916 = vertical916
                )
                val clipId = repo.saveVideoClip(clip)
                repo.queueClipForPublication(clip.copy(id = clipId), scheduleTimestampMs)
                postFeedback("Corte salvo na galeria (Movies/LivePulseStudio) e adicionado à Central de Publicações!")
            } else {
                postFeedback("Erro na exportação Media3: ${result.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun preparePublicationOnly(
        title: String,
        description: String,
        hashtags: String,
        vertical916: Boolean,
        scheduledAtMs: Long?
    ) {
        viewModelScope.launch {
            val clip = VideoClipEntity(
                title = title,
                description = description,
                hashtags = hashtags,
                sourceUri = "",
                convertToVertical916 = vertical916
            )
            val id = repo.saveVideoClip(clip)
            repo.queueClipForPublication(clip.copy(id = id), scheduledAtMs)
            postFeedback("Publicação preparada na fila (status local — exporte um vídeo para envio ao YouTube).")
        }
    }

    fun uploadPublicationToYouTube(item: PublicationItemEntity) {
        viewModelScope.launch {
            val result = repo.uploadOrSchedulePublicationToYouTube(item)
            if (result.isSuccess) {
                postFeedback("Vídeo enviado/agendado no YouTube com sucesso!")
            } else {
                postFeedback(result.exceptionOrNull()?.localizedMessage ?: "Falha ao publicar")
            }
        }
    }

    fun deleteMoment(id: Long) = viewModelScope.launch { repo.deleteMoment(id) }
    fun deleteClip(id: Long) = viewModelScope.launch { repo.deleteClip(id) }
    fun deletePublication(id: Long) = viewModelScope.launch { repo.deletePublication(id) }

    fun signInWithGoogle(context: Context) {
        viewModelScope.launch {
            runCatching { app.firebaseGoogleAuthManager.signIn(context) }
                .onSuccess { user ->
                    _firebaseUser.value = user
                    postFeedback("Login do aplicativo concluído com a conta Google.")
                }
                .onFailure { error ->
                    postFeedback("Falha no login do aplicativo: ${error.localizedMessage ?: "tente novamente"}")
                }
        }
    }

    fun signOutGoogle(context: Context) {
        viewModelScope.launch {
            runCatching { app.firebaseGoogleAuthManager.signOut(context) }
                .onSuccess {
                    _firebaseUser.value = null
                    postFeedback("Sessão do aplicativo encerrada. A autorização do YouTube permanece independente.")
                }
                .onFailure { error ->
                    postFeedback("Não foi possível encerrar a sessão Google: ${error.localizedMessage ?: "erro desconhecido"}")
                }
        }
    }

    fun connectYouTubeGoogle(
        activityContext: Context,
        launchResolution: (IntentSenderRequest) -> Unit
    ) {
        viewModelScope.launch {
            app.oauthManager.launchAuthorizationFlow(
                activityContext = activityContext,
                onResolution = launchResolution,
                onAuthorized = { accessToken ->
                    viewModelScope.launch {
                        val result = app.oauthManager.persistAccessToken(accessToken)
                        repo.refreshAccountStateSync()
                        result.fold(
                            onSuccess = { tokens ->
                                postFeedback("Conta Google conectada ao YouTube: ${tokens.channelTitle.ifBlank { "Canal autorizado" }}")
                            },
                            onFailure = { error ->
                                postFeedback("Não foi possível concluir a conexão com o YouTube: ${error.localizedMessage ?: "erro desconhecido"}")
                            }
                        )
                    }
                },
                onFailure = { error ->
                    postFeedback("Falha na autorização do Google: ${error.localizedMessage ?: "tente novamente"}")
                }
            )
        }
    }

    fun handleGoogleAuthorizationIntent(activityContext: Context, intent: Intent?) {
        viewModelScope.launch {
            val result = app.oauthManager.handleAuthorizationResult(activityContext, intent)
            repo.refreshAccountStateSync()
            result.fold(
                onSuccess = { tokens ->
                    postFeedback("Conta Google conectada ao YouTube: ${tokens.channelTitle.ifBlank { "Canal autorizado" }}")
                },
                onFailure = { error ->
                    postFeedback("Não foi possível concluir a autorização: ${error.localizedMessage ?: "erro desconhecido"}")
                }
            )
        }
    }

    fun googleAuthorizationCancelled() {
        postFeedback("A autorização do Google foi cancelada. Nenhuma alteração foi aplicada.")
    }

    fun disconnectYouTube() {
        viewModelScope.launch {
            app.oauthManager.disconnect()
            repo.refreshAccountStateSync()
            postFeedback("Conta YouTube desconectada e tokens removidos do Keystore.")
        }
    }

    fun updatePreferences(transform: (StudioPreferences) -> StudioPreferences) {
        viewModelScope.launch { repo.updatePreferences(transform) }
    }

    fun exportBackupJson(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val json = repo.exportLocalBackupJson()
            onReady(json)
            postFeedback("Resumo de backup JSON gerado com sucesso.")
        }
    }

    fun clearLogs() = viewModelScope.launch { repo.clearLogs() }

    fun dismissFeedback() {
        _feedbackBanner.value = null
    }

    private companion object {
        const val DIAGNOSTIC_TAG = "NLiveStreamDiag"
        const val VIEWER_REFRESH_INTERVAL_MS = 30_000L
        const val CHAT_RETRY_INTERVAL_MS = 6_000L
        const val CHAT_MIN_INTERVAL_MS = 3_000L
        const val CHAT_MAX_INTERVAL_MS = 30_000L
        const val CHAT_ID_REFRESH_INTERVAL_MS = 8_000L
    }

    private fun postFeedback(msg: String) {
        _feedbackBanner.value = msg
    }

    private fun startYouTubeChatPolling(session: BroadcastSessionEntity) {
        chatPollingJob?.cancel()
        chatPollingJob = viewModelScope.launch {
            var pollingSession = session
            var nextToken: String? = null
            var nextViewerRefreshAtMs = 0L
            var nextChatIdRefreshAtMs = 0L
            while (isActive) {
                val now = System.currentTimeMillis()

                // Some YouTube bind responses omit liveChatId. Re-read the broadcast
                // resource at a throttled interval until the chat becomes available.
                if (pollingSession.activeLiveChatId.isNullOrBlank() && now >= nextChatIdRefreshAtMs) {
                    pollingSession = try {
                        repo.refreshActiveLiveChatId(pollingSession)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w(DIAGNOSTIC_TAG, "Unable to recover YouTube live chat ID; will retry", error)
                        pollingSession
                    }
                    nextChatIdRefreshAtMs = now + CHAT_ID_REFRESH_INTERVAL_MS
                    // Keep the recovered chat ID in the shared active session too.
                    // The polling coroutine uses a local copy; without this update,
                    // the floating composer could keep sending with a stale session
                    // whose activeLiveChatId is still blank.
                    if (!pollingSession.activeLiveChatId.isNullOrBlank()) {
                        val active = _activeSession.value
                        if (active?.id == pollingSession.id &&
                            active.activeLiveChatId != pollingSession.activeLiveChatId
                        ) {
                            _activeSession.value = pollingSession
                            Log.i(DIAGNOSTIC_TAG, "Recovered YouTube live chat ID synchronized with active session")
                        }
                    }
                }

                // A transient HTTP/socket/serialization failure must not terminate
                // the polling coroutine for the rest of the live session.
                val chatResult = try {
                    if (!pollingSession.activeLiveChatId.isNullOrBlank()) {
                        repo.pollYouTubeLiveChat(pollingSession, nextToken)
                    } else {
                        null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(DIAGNOSTIC_TAG, "YouTube Live Chat polling failed; will retry", error)
                    null
                }

                if (chatResult != null) {
                    nextToken = chatResult.first
                }

                // Viewer statistics are much slower-changing than chat. Keep this request
                // independent from chat polling to avoid unnecessary YouTube API traffic.
                if (now >= nextViewerRefreshAtMs) {
                    _liveViewersCount.value = runCatching {
                        repo.fetchLiveConcurrentViewers(pollingSession)
                    }.getOrNull()
                    nextViewerRefreshAtMs = now + VIEWER_REFRESH_INTERVAL_MS
                }

                _topTopics.value = repo.aiAnalyzer.getTopRecurringTopics(5)
                val chatDelay = chatResult?.second ?: CHAT_RETRY_INTERVAL_MS
                delay(chatDelay.coerceIn(CHAT_MIN_INTERVAL_MS, CHAT_MAX_INTERVAL_MS))
            }
        }
    }



    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    override fun onCleared() {
        super.onCleared()
        chatPollingJob?.cancel()
    }
}
