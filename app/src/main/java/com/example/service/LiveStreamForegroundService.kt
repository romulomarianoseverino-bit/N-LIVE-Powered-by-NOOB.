package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.LivePulseApplication
import com.example.diagnostics.StartupFailureRecorder
import com.example.MainActivity
import com.example.media.LiveStreamEngine
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class LiveStreamForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Foreground service created")
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand action=${intent?.action ?: "null"} startId=$startId flags=$flags")
        if (intent?.action == ACTION_STOP) {
            Log.w(TAG, "Stop action received from notification/service command")
            (application as? LivePulseApplication)?.let { app ->
                app.liveStreamEngine.stopAll(LiveStreamEngine.NOTIFICATION_STOP_REASON)
            }
            runCatching { diagnostics.stop() }
            hideFloatingControls()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Transmissão ao Vivo Ativa"
        val screenCapture = intent?.getBooleanExtra(EXTRA_SCREEN_CAPTURE, false) == true
        StartupFailureRecorder.beginIfInactive(if (screenCapture) "screen_capture" else "camera_stream")
        StartupFailureRecorder.stage("foreground_service_onStartCommand screenCapture=$screenCapture")
        Log.i(TAG, "Starting foreground notification format=${intent?.getStringExtra(EXTRA_FORMAT) ?: "16:9"}")
        val formatLabel = intent?.getStringExtra(EXTRA_FORMAT) ?: "16:9"
        val notification = buildOngoingNotification(title, formatLabel)

        // A screen broadcast that mixes microphone and device playback must run with
        // both mediaProjection and microphone foreground-service types. Camera is only
        // required for the camera source.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cameraGranted = screenCapture ||
                checkSelfPermission(android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val microphoneGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!cameraGranted || !microphoneGranted) {
                Log.e(TAG, "Foreground start rejected: cameraGranted=$cameraGranted microphoneGranted=$microphoneGranted screenCapture=$screenCapture")
                StartupFailureRecorder.stage("foreground_service_precheck_rejected cameraGranted=$cameraGranted microphoneGranted=$microphoneGranted")
                pendingStart?.complete(false)
                pendingStart = null
                StartupFailureRecorder.finish("foreground_service_precheck_rejected")
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val types = if (screenCapture) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID_LIVE, notification, types)
            } else {
                startForeground(NOTIFICATION_ID_LIVE, notification)
            }
            StartupFailureRecorder.stage("foreground_notification_started")
            pendingStart?.complete(true)
            pendingStart = null
            diagnostics.start()
            StartupFailureRecorder.stage("diagnostics_monitor_started")
            showFloatingControlsIfAllowed()
        } catch (error: SecurityException) {
            StartupFailureRecorder.recordException("SERVICE_SECURITY_EXCEPTION", "Falha ao iniciar serviço em primeiro plano", error)
            StartupFailureRecorder.finish("foreground_service_security_exception")
            Log.e(TAG, "Foreground service permission/security failure: " + error.message, error)
            pendingStart?.complete(false)
            pendingStart = null
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (error: IllegalArgumentException) {
            StartupFailureRecorder.recordException("SERVICE_CONFIGURATION_EXCEPTION", "Tipo/configuração do serviço em primeiro plano", error)
            StartupFailureRecorder.finish("foreground_service_configuration_exception")
            Log.e(TAG, "Foreground service type/configuration failure: " + error.message, error)
            pendingStart?.complete(false)
            pendingStart = null
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (error: RuntimeException) {
            StartupFailureRecorder.recordException("SERVICE_START_RUNTIME_EXCEPTION", "Falha inesperada ao ativar o serviço em primeiro plano", error)
            StartupFailureRecorder.finish("foreground_service_runtime_exception")
            Log.e(TAG, "Unexpected foreground service startup failure", error)
            pendingStart?.complete(false)
            pendingStart = null
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private var floatingControls: FloatingControlOverlay? = null
    private var liveHudOverlay: LiveHudOverlay? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var hudUpdatesJob: Job? = null
    private var liveChatPollingJob: Job? = null
    private var screenRecordingStartJob: Job? = null
    private val diagnostics: LiveDiagnosticsMonitor by lazy {
        LiveDiagnosticsMonitor(this, (application as LivePulseApplication).liveStreamEngine)
    }

    private fun showFloatingControlsIfAllowed() {
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Floating controls skipped: SYSTEM_ALERT_WINDOW permission is not granted")
            StartupFailureRecorder.stage("floating_overlay_skipped_no_overlay_permission")
            return
        }
        val app = application as? LivePulseApplication ?: return
        val engine = app.liveStreamEngine
        startLiveHudUpdates(app)
        if (floatingControls == null) {
            floatingControls = FloatingControlOverlay(
                context = this,
                onPause = { engine.pauseLocalRecording(); floatingControls?.update() },
                onResume = { engine.resumeLocalRecording(); floatingControls?.update() },
                onStopRecording = {
                    val current = engine.state.value
                    if (!current.isStreaming && (current.isRecordingLocal || current.isScreenRecordingArmed)) {
                        val wasRecording = current.isRecordingLocal
                        val saved = engine.stopScreenRecordingOnly()
                        (application as? LivePulseApplication)?.audioEngine?.setLiveCaptureActive(false)
                        val message = when {
                            !wasRecording -> "Preparação da gravação cancelada."
                            !saved.isNullOrBlank() -> "Vídeo salvo em Movies/N LIVE."
                            else -> "Gravação encerrada. Não foi possível confirmar a publicação na galeria."
                        }
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    } else {
                        engine.stopLocalRecording()
                    }
                    floatingControls?.update()
                    if (!engine.state.value.isStreaming) {
                        floatingControls?.hide()
                        floatingControls = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                },
                onStartRecording = {
                    if (engine.state.value.isScreenRecordingArmed) {
                        if (screenRecordingStartJob?.isActive != true) {
                            screenRecordingStartJob = serviceScope.launch {
                                Toast.makeText(this@LiveStreamForegroundService, "A gravação começa em 3...", Toast.LENGTH_SHORT).show()
                                delay(1_000L)
                                if (!engine.state.value.isScreenRecordingArmed) return@launch
                                Toast.makeText(this@LiveStreamForegroundService, "2...", Toast.LENGTH_SHORT).show()
                                delay(1_000L)
                                if (!engine.state.value.isScreenRecordingArmed) return@launch
                                Toast.makeText(this@LiveStreamForegroundService, "1...", Toast.LENGTH_SHORT).show()
                                delay(1_000L)
                                if (!engine.state.value.isScreenRecordingArmed) return@launch
                                val liveApp = application as? LivePulseApplication
                                liveApp?.audioEngine?.setLiveCaptureActive(true)
                                val started = engine.startPreparedScreenRecordingOnly()
                                if (started.isNullOrBlank()) {
                                    liveApp?.audioEngine?.setLiveCaptureActive(false)
                                    Toast.makeText(this@LiveStreamForegroundService, "Não foi possível iniciar a gravação.", Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(this@LiveStreamForegroundService, "Gravação iniciada.", Toast.LENGTH_SHORT).show()
                                }
                                floatingControls?.update()
                            }
                        }
                    } else {
                        engine.startLocalRecordingWhileStreaming(System.currentTimeMillis())
                        floatingControls?.update()
                    }
                },
                onStopLive = {
                    engine.stopAll(LiveStreamEngine.NOTIFICATION_STOP_REASON)
                    floatingControls?.hide()
                    floatingControls = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                },
                onPauseLive = { engine.pauseLive(); floatingControls?.update() },
                onResumeLive = { engine.resumeLive(); floatingControls?.update() },
                livePausedProvider = { engine.state.value.isLivePaused },
                canPauseLiveProvider = { engine.canPauseLive() },
                stateProvider = { Triple(engine.state.value.isRecordingLocal, engine.state.value.isRecordingPaused, engine.isScreenCaptureStreaming()) },
                screenRecordingArmedProvider = { engine.state.value.isScreenRecordingArmed },
                connectingProvider = { engine.state.value.isConnecting },
                audioVolumeProvider = {
                    val audio = (application as LivePulseApplication).audioEngine.state.value
                    Triple(audio.micGain, audio.musicTargetGain, engine.currentInternalAudioVolume())
                },
                onMicVolumeChange = { value ->
                    (application as LivePulseApplication).audioEngine.setManualMicVolume(value)
                    engine.updateAudioMix(value)
                },
                diagnosticsSummaryProvider = { diagnostics.summary() },
                onShowDiagnostics = { floatingControls?.showDiagnostics() },
                onShareDiagnostics = { shareDiagnosticsReport() },
                onShareLive = { shareLiveLink() },
                onAutoRepair = { runSafeAutoRepair() },
                onMusicVolumeChange = { value ->
                    (application as LivePulseApplication).audioEngine.setManualMusicVolume(value)
                },
                onInternalAudioVolumeChange = { value -> engine.updateInternalAudioVolume(value); floatingControls?.update() }
            )
        }
        runCatching {
            floatingControls?.show()
            StartupFailureRecorder.stage("floating_overlay_attached")
            Log.i(TAG, "Floating controls attached to WindowManager")
        }.onFailure {
            StartupFailureRecorder.recordException(
                "FLOATING_OVERLAY_ATTACH_FAILED",
                "Falha ao anexar os controles flutuantes à tela",
                it
            )
            Log.e(TAG, "Unable to show floating controls", it)
        }
    }

    /**
     * Diagnoses common app-controlled UI faults and applies only safe repairs.
     * It deliberately never stops, restarts, or changes an active RTMP stream.
     */
    private fun runSafeAutoRepair() {
        val app = application as? LivePulseApplication ?: return
        val engine = app.liveStreamEngine
        val before = engine.state.value
        StartupFailureRecorder.stage(
            "AUTO_REPAIR_STARTED streaming=${before.isStreaming} connecting=${before.isConnecting} overlayPermission=${Settings.canDrawOverlays(this)}"
        )
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "A permissão de sobreposição está desativada. Ative-a nas configurações do Android. A transmissão não foi alterada.",
                Toast.LENGTH_LONG
            ).show()
            StartupFailureRecorder.stage("AUTO_REPAIR_BLOCKED overlay_permission_missing")
            return
        }

        try {
            val controls = floatingControls
            val controlsRecovered = if (controls == null) {
                showFloatingControlsIfAllowed()
                floatingControls?.repairWindowSafely() == true
            } else {
                controls.repairWindowSafely()
            }
            val hudRecovered = if (before.isStreaming || before.isConnecting) {
                if (liveHudOverlay == null) {
                    startLiveHudUpdates(app)
                    liveHudOverlay?.repairSafely() == true
                } else {
                    liveHudOverlay?.repairSafely() == true
                }
            } else true
            floatingControls?.update()
            val after = engine.state.value
            val streamPreserved = before.isStreaming == after.isStreaming &&
                before.isConnecting == after.isConnecting
            val message = when {
                !controlsRecovered || !hudRecovered -> "A verificação encontrou uma falha em uma janela flutuante. O erro foi registrado; a transmissão não foi encerrada."
                !streamPreserved -> "A interface foi verificada, mas o estado da transmissão mudou durante o teste. O N LIVE não tentou reiniciá-la."
                else -> "Verificação concluída. As janelas foram atualizadas e a transmissão foi preservada."
            }
            StartupFailureRecorder.stage("AUTO_REPAIR_FINISHED controlsRecovered=$controlsRecovered hudRecovered=$hudRecovered streamPreserved=$streamPreserved")
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } catch (error: RuntimeException) {
            StartupFailureRecorder.recordException(
                "AUTO_REPAIR_RUNTIME_EXCEPTION",
                "Falha durante diagnóstico e recuperação automática segura",
                error
            )
            Toast.makeText(this, "Não foi possível corrigir automaticamente. O erro foi registrado para análise.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startLiveHudUpdates(app: LivePulseApplication) {
        if (liveHudOverlay == null) {
            liveHudOverlay = LiveHudOverlay(this) { message ->
                serviceScope.launch {
                    val activeSession = app.repository.sessionsFlow.first()
                        .firstOrNull { it.lifecycleState == "LIVE" }
                    if (activeSession == null) {
                        Toast.makeText(this@LiveStreamForegroundService, "Nenhuma live ativa encontrada.", Toast.LENGTH_SHORT).show()
                    } else {
                        val result = app.repository.sendChatMessageToYouTube(activeSession, message)
                        result.onSuccess {
                            Toast.makeText(this@LiveStreamForegroundService, "Comentário enviado ao chat do YouTube.", Toast.LENGTH_SHORT).show()
                        }.onFailure { error ->
                            Toast.makeText(this@LiveStreamForegroundService, error.localizedMessage ?: "Não foi possível enviar o comentário.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            runCatching { liveHudOverlay?.show() }
                .onFailure { Log.w(TAG, "Unable to attach read-only live HUD", it); liveHudOverlay = null }
        }
        startOverlayYouTubePolling(app)
        if (hudUpdatesJob?.isActive == true) return
        hudUpdatesJob = serviceScope.launch {
            combine(
                app.repository.sessionsFlow,
                app.repository.approvedMessagesFlow,
                app.repository.liveConcurrentViewers
            ) { sessions, messages, viewers ->
                val liveSession = sessions.firstOrNull { it.lifecycleState == "LIVE" }
                val sessionId = liveSession?.id
                val recentMessages = if (sessionId == null) emptyList()
                    else messages.asSequence()
                        .filter { it.sessionId == sessionId }
                        .sortedByDescending { it.receivedAtMs }
                        .take(3)
                        .toList()
                Triple(if (liveSession != null) viewers else null, recentMessages, liveSession != null)
            }.collect { (viewers, messages, isLive) ->
                liveHudOverlay?.update(viewers, messages, isLive)
            }
        }
    }

    /**
     * Keeps the real YouTube chat and concurrent-viewer count alive while the
     * overlay service is running, even when MainActivity/ViewModel is in background.
     * The repository flag prevents the StudioViewModel from polling the same chat twice.
     */
    private fun startOverlayYouTubePolling(app: LivePulseApplication) {
        if (liveChatPollingJob?.isActive == true) return
        app.repository.overlayChatPollingActive = true
        liveChatPollingJob = serviceScope.launch {
            var pollingSession: com.example.data.local.BroadcastSessionEntity? = null
            var nextPageToken: String? = null
            var nextViewerRefreshAtMs = 0L
            var nextChatIdRefreshAtMs = 0L

            while (isActive) {
                try {
                    val liveSession = app.repository.sessionsFlow.first()
                        .firstOrNull { it.lifecycleState == "LIVE" }

                    if (liveSession == null) {
                        pollingSession = null
                        nextPageToken = null
                        delay(3_000L)
                        continue
                    }

                    if (pollingSession?.id != liveSession.id) {
                        pollingSession = liveSession
                        nextPageToken = null
                        nextViewerRefreshAtMs = 0L
                        nextChatIdRefreshAtMs = 0L
                    }

                    var current = pollingSession ?: liveSession
                    val now = System.currentTimeMillis()

                    if (current.activeLiveChatId.isNullOrBlank() && now >= nextChatIdRefreshAtMs) {
                        current = try {
                            app.repository.refreshActiveLiveChatId(current)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w(TAG, "Não foi possível recuperar o ID do chat ao vivo; nova tentativa será feita.", error)
                            current
                        }
                        pollingSession = current
                        nextChatIdRefreshAtMs = now + 20_000L
                    }

                    val chatResult = try {
                        if (!current.activeLiveChatId.isNullOrBlank()) {
                            app.repository.pollYouTubeLiveChat(current, nextPageToken)
                        } else null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w(TAG, "Falha temporária ao atualizar o chat da transmissão.", error)
                        null
                    }

                    if (chatResult != null) nextPageToken = chatResult.first

                    if (now >= nextViewerRefreshAtMs) {
                        runCatching {
                            app.repository.fetchLiveConcurrentViewers(current)
                        }.onFailure {
                            Log.w(TAG, "Não foi possível atualizar o contador de espectadores simultâneos.", it)
                        }
                        nextViewerRefreshAtMs = now + 30_000L
                    }

                    val waitMs = (chatResult?.second ?: 6_000L).coerceIn(3_000L, 30_000L)
                    delay(waitMs)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Rotina de atualização do chat/contador será retomada.", error)
                    delay(6_000L)
                }
            }
        }
    }

    private fun shareLiveLink() {
        val app = application as? LivePulseApplication
        val channelId = app?.repository?.accountState?.value?.channelId
        if (channelId.isNullOrBlank()) {
            Toast.makeText(this, "Conecte o canal do YouTube para compartilhar a live.", Toast.LENGTH_LONG).show()
            return
        }
        val liveUrl = "https://www.youtube.com/channel/$channelId/live"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Minha transmissão N LIVE")
            putExtra(Intent.EXTRA_TEXT, liveUrl)
        }
        runCatching {
            startActivity(Intent.createChooser(sendIntent, "Compartilhar minha Live").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Log.e(TAG, "Unable to share live link", it)
            Toast.makeText(this, "Não foi possível abrir o compartilhamento.", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareDiagnosticsReport() {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Relatório técnico N LIVE")
            putExtra(Intent.EXTRA_TEXT, diagnostics.reportText() + "\n\n" + StartupFailureRecorder.reportText(this@LiveStreamForegroundService))
        }
        runCatching {
            startActivity(Intent.createChooser(sendIntent, "Compartilhar relatório N LIVE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.e(TAG, "Unable to share diagnostics", it) }
    }

    private fun hideFloatingControls() {
        hudUpdatesJob?.cancel()
        hudUpdatesJob = null
        liveChatPollingJob?.cancel()
        liveChatPollingJob = null
        (application as? LivePulseApplication)?.repository?.overlayChatPollingActive = false
        liveHudOverlay?.hide()
        liveHudOverlay = null
        floatingControls?.hide()
        floatingControls = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        StartupFailureRecorder.stage("foreground_service_task_removed")
        Log.w(TAG, "Service onTaskRemoved: task removed; service will remain unless system stops it")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        StartupFailureRecorder.stage("foreground_service_onDestroy")
        runCatching { diagnostics.stop() }
            .onFailure {
                StartupFailureRecorder.recordException(
                    "DIAGNOSTICS_STOP_FAILED",
                    "Falha ao encerrar monitor de diagnóstico do serviço",
                    it
                )
            }
        screenRecordingStartJob?.cancel()
        screenRecordingStartJob = null
        hideFloatingControls()
        serviceScope.cancel()
        Log.w(TAG, "Foreground service destroyed")
        super.onDestroy()
    }

    private fun buildOngoingNotification(streamTitle: String, formatLabel: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LiveStreamForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("N Live ($formatLabel)")
            .setContentText(streamTitle)
            .setOngoing(true)
            .setContentIntent(pendingOpen)
            .addAction(0, "Encerrar transmissão", pendingStop)
            .build()
    }

    companion object {
        private const val TAG = "NLiveStreamDiag"
        const val CHANNEL_LIVE = "livepulse_live_channel"
        const val CHANNEL_ALERTS = "livepulse_alerts_channel"
        private const val NOTIFICATION_ID_LIVE = 4001
        const val ACTION_START = "com.example.service.START_LIVE"
        const val ACTION_STOP = "com.example.service.STOP_LIVE"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_FORMAT = "extra_format"
        const val EXTRA_SCREEN_CAPTURE = "extra_screen_capture"
        @Volatile private var pendingStart: CompletableDeferred<Boolean>? = null

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val liveChannel = NotificationChannel(
                CHANNEL_LIVE,
                context.getString(R.string.channel_live_service_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_live_service_desc)
            }
            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.channel_chat_alerts_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_chat_alerts_desc)
            }
            nm.createNotificationChannel(liveChannel)
            nm.createNotificationChannel(alertsChannel)
        }

        fun postChatOrMomentAlert(context: Context, title: String, body: String, notificationId: Int) {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val openIntent = PendingIntent.getActivity(
                context,
                notificationId,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
            runCatching { nm.notify(notificationId, notif) }
        }

        fun start(context: Context, title: String, formatLabel: String, screenCapture: Boolean = false): Deferred<Boolean> {
            val operation = if (screenCapture) "screen_capture" else "camera_stream"
            StartupFailureRecorder.beginIfInactive(operation)
            StartupFailureRecorder.stage("foreground_service_launch_requested screenCapture=$screenCapture")
            val intent = Intent(context, LiveStreamForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_FORMAT, formatLabel)
                putExtra(EXTRA_SCREEN_CAPTURE, screenCapture)
            }
            val completion = CompletableDeferred<Boolean>()
            pendingStart = completion
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                StartupFailureRecorder.stage("foreground_service_launch_dispatched")
            } catch (error: RuntimeException) {
                StartupFailureRecorder.recordException(
                    "FOREGROUND_SERVICE_LAUNCH_REJECTED",
                    "O Android recusou a solicitação de iniciar o serviço em primeiro plano",
                    error
                )
                StartupFailureRecorder.finish("foreground_service_launch_rejected")
                pendingStart = null
                completion.complete(false)
            }
            return completion
        }

        fun stop(context: Context) {
            val intent = Intent(context, LiveStreamForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
