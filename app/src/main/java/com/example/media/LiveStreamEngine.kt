package com.example.media

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.util.Log
import com.example.domain.model.StreamFormat
import com.pedro.common.ConnectChecker
import com.pedro.library.rtmp.RtmpCamera2
import com.pedro.library.rtmp.RtmpDisplay
import com.pedro.library.view.OpenGlView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class LiveStreamTransportState(
    val isPreviewActive: Boolean = false,
    val isConnecting: Boolean = false,
    val isStreaming: Boolean = false,
    val isRecordingLocal: Boolean = false,
    val currentBitrateBps: Long = 0L,
    val localRecordingPath: String? = null,
    val connectionMessage: String = "Câmera pronta para transmissão"
)

/**
 * Manages live video/audio encoding, RTMP/RTMPS transmission to YouTube,
 * and simultaneous local MP4 recording for the AI Clip Studio using RootEncoder.
 */
class LiveStreamEngine(private val context: Context) : ConnectChecker {

    private var rtmpCamera2: RtmpCamera2? = null
    private var rtmpDisplay: RtmpDisplay? = null
    private var attachedView: OpenGlView? = null

    private val _state = MutableStateFlow(LiveStreamTransportState())
    val state: StateFlow<LiveStreamTransportState> = _state.asStateFlow()

    var onStreamConnected: (() -> Unit)? = null
    var onStreamDisconnected: ((String?) -> Unit)? = null

    fun attachPreview(openGlView: OpenGlView, format: StreamFormat) {
        if (attachedView === openGlView && rtmpCamera2 != null) return
        attachedView = openGlView
        rtmpCamera2 = RtmpCamera2(openGlView, this)
        startPreviewIfPossible(format)
    }

    fun startPreviewIfPossible(format: StreamFormat) {
        val cam = rtmpCamera2 ?: return
        if (!cam.isOnPreview) {
            runCatching {
                cam.startPreview(format.width, format.height)
                _state.value = _state.value.copy(
                    isPreviewActive = true,
                    connectionMessage = "Prévia ${format.aspectRatioText} ativa"
                )
            }
        }
    }

    fun switchCamera() {
        runCatching { rtmpCamera2?.switchCamera() }
    }

    fun startLocalRecordingOnly(format: StreamFormat, sessionId: Long): String? {
        val cam = rtmpCamera2 ?: return null
        val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
        if (!recDir.exists()) recDir.mkdirs()
        val outFile = File(recDir, "live_${sessionId}_${System.currentTimeMillis()}.mp4")
        val prepared = cam.prepareAudio() && cam.prepareVideo(
            format.width,
            format.height,
            30,
            3500 * 1000,
            0
        )
        if (!prepared) {
            _state.value = _state.value.copy(connectionMessage = "Falha ao preparar encoder de vídeo/áudio")
            return null
        }
        return runCatching {
            cam.startRecord(outFile.absolutePath)
            _state.value = _state.value.copy(
                isRecordingLocal = true,
                localRecordingPath = outFile.absolutePath,
                connectionMessage = "Gravação local ativa (${format.shortLabel})"
            )
            outFile.absolutePath
        }.getOrNull()
    }

    fun startRtmpAndOptionalRecord(
        rtmpUrl: String,
        format: StreamFormat,
        bitrateKbps: Int,
        recordLocally: Boolean,
        sessionId: Long
    ): Boolean {
        Log.i(TAG, "startRtmp requested format=${format.shortLabel} bitrateKbps=$bitrateKbps recordLocally=$recordLocally sessionId=$sessionId cameraAttached=${rtmpCamera2 != null}")
        val cam = rtmpCamera2 ?: run {
            Log.e(TAG, "startRtmp aborted: encoder/camera instance is null")
            _state.value = _state.value.copy(connectionMessage = "Captura de vídeo não está preparada")
            return false
        }
        val prepared = cam.prepareAudio(128 * 1000, 44_100, true) &&
            cam.prepareVideo(format.width, format.height, 30, bitrateKbps * 1000, 2)
        if (!prepared) {
            Log.e(TAG, "Encoder preparation failed width=${format.width} height=${format.height}")
            _state.value = _state.value.copy(connectionMessage = "Codec incompatível com ${format.width}x${format.height}")
            return false
        }

        var localPath: String? = null
        var recordingError: String? = null
        if (recordLocally) {
            val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
            if (!recDir.exists() && !recDir.mkdirs()) {
                recordingError = "Não foi possível criar a pasta de gravações."
            } else {
                val outFile = File(recDir, "live_${sessionId}_${System.currentTimeMillis()}.mp4")
                val recordResult = runCatching { cam.startRecord(outFile.absolutePath) }
                if (recordResult.isSuccess) {
                    localPath = outFile.absolutePath
                } else {
                    recordingError = "A transmissão continuará sem gravação local: ${recordResult.exceptionOrNull()?.localizedMessage.orEmpty()}"
                }
            }
        }

        _state.value = _state.value.copy(
            isConnecting = true,
            isStreaming = false,
            isRecordingLocal = localPath != null,
            localRecordingPath = localPath,
            connectionMessage = recordingError ?: "Conectando ingestão YouTube RTMP..."
        )

        return runCatching {
            Log.i(TAG, "Calling RootEncoder startStream")
            cam.startStream(rtmpUrl)
            Log.i(TAG, "RootEncoder startStream returned without synchronous exception")
            true
        }.getOrElse { error ->
            Log.e(TAG, "startStream threw ${error.javaClass.simpleName}: ${error.localizedMessage}", error)
            if (localPath != null) runCatching { if (cam.isRecording) cam.stopRecord() }
            _state.value = _state.value.copy(
                isConnecting = false,
                isStreaming = false,
                isRecordingLocal = false,
                localRecordingPath = null,
                connectionMessage = "Não foi possível iniciar o RTMP: ${error.localizedMessage.orEmpty()}"
            )
            false
        }
    }

    /** Records the Android screen locally without starting an RTMP/YouTube broadcast. */
    fun startScreenRecordingOnly(format: StreamFormat, sessionId: Long, resultCode: Int, resultData: Intent): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            _state.value = _state.value.copy(connectionMessage = "Gravação de tela exige Android 5.0 ou superior")
            return null
        }
        if (rtmpDisplay?.isStreaming == true || rtmpDisplay?.isRecording == true || _state.value.isRecordingLocal) {
            _state.value = _state.value.copy(connectionMessage = "Já existe uma captura ou gravação ativa")
            return null
        }
        val display = RtmpDisplay(context, false, this)
        rtmpDisplay = display
        return runCatching {
            display.setIntentResult(resultCode, resultData)
            val dpi = context.resources.displayMetrics.densityDpi
            check(display.prepareVideo(format.width, format.height, 30, 5_000_000, 0, dpi)) {
                "O codificador não aceitou a resolução ${format.width}x${format.height}"
            }
            val audioReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                display.prepareInternalAudio(128_000, 44_100, true)
            } else {
                display.prepareAudio(128_000, 44_100, true)
            }
            check(audioReady) { "Não foi possível preparar o áudio para a gravação" }
            val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
            check((recDir.exists() || recDir.mkdirs()) && recDir.isDirectory) { "Não foi possível criar a pasta de gravações" }
            val outFile = File(recDir, "screen_${sessionId}_${System.currentTimeMillis()}.mp4")
            display.startRecord(outFile.absolutePath)
            check(display.isRecording) { "O gravador não iniciou" }
            _state.value = _state.value.copy(isPreviewActive = false, isConnecting = false, isStreaming = false,
                isRecordingLocal = true, localRecordingPath = outFile.absolutePath,
                connectionMessage = "Gravação da tela ativa (${format.shortLabel})")
            outFile.absolutePath
        }.getOrElse { error ->
            Log.e(TAG, "Screen-only recording start failed: ${error.localizedMessage}", error)
            runCatching { if (display.isRecording) display.stopRecord() }
            runCatching { if (display.isStreaming) display.stopStream() }
            rtmpDisplay = null
            _state.value = _state.value.copy(isConnecting = false, isStreaming = false, isRecordingLocal = false,
                localRecordingPath = null, connectionMessage = "Não foi possível gravar a tela: ${error.localizedMessage ?: "erro desconhecido"}")
            null
        }
    }

    fun stopScreenRecordingOnly(): String? {
        val display = rtmpDisplay ?: return null
        val savedPath = _state.value.localRecordingPath
        runCatching {
            if (display.isRecording) display.stopRecord()
            if (display.isStreaming) display.stopStream()
        }.onFailure { Log.e(TAG, "Screen recording stop failed", it) }
        rtmpDisplay = null
        _state.value = _state.value.copy(isConnecting = false, isStreaming = false, isRecordingLocal = false,
            localRecordingPath = null, currentBitrateBps = 0L, connectionMessage = "Gravação da tela encerrada")
        return savedPath
    }
    /** Starts a real Android MediaProjection screen capture and sends it to RTMP. */
    fun startScreenCaptureAndOptionalRecord(
        rtmpUrl: String, format: StreamFormat, bitrateKbps: Int,
        recordLocally: Boolean, sessionId: Long, resultCode: Int, resultData: Intent
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            _state.value = _state.value.copy(connectionMessage = "Captura de tela exige Android 5.0 ou superior")
            return false
        }
        if (rtmpDisplay?.isStreaming == true || rtmpDisplay?.isRecording == true) {
            _state.value = _state.value.copy(connectionMessage = "Já existe uma captura de tela ativa")
            return false
        }
        val display = RtmpDisplay(context, false, this)
        rtmpDisplay = display
        return runCatching {
            display.setIntentResult(resultCode, resultData)
            val dpi = context.resources.displayMetrics.densityDpi
            check(display.prepareVideo(format.width, format.height, 30, bitrateKbps * 1000, 0, dpi)) {
                "O codificador não aceitou a resolução " + format.width + "x" + format.height
            }
            val audioReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                display.prepareInternalAudio(128 * 1000, 44_100, true)
            } else {
                display.prepareAudio(128 * 1000, 44_100, true)
            }
            check(audioReady) { "Não foi possível preparar o áudio da captura de tela" }

            if (recordLocally) {
                val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
                if (!recDir.exists()) recDir.mkdirs()
                val outFile = File(recDir, "screen_live_" + sessionId + "_" + System.currentTimeMillis() + ".mp4")
                runCatching { display.startRecord(outFile.absolutePath) }
                    .onSuccess {
                        _state.value = _state.value.copy(isRecordingLocal = true, localRecordingPath = outFile.absolutePath)
                    }
                    .onFailure { Log.e(TAG, "Local screen recording could not start", it) }
            }
            _state.value = _state.value.copy(
                isPreviewActive = false, isConnecting = true, isStreaming = false,
                connectionMessage = "Capturando a tela do celular e conectando ao YouTube..."
            )
            display.startStream(rtmpUrl)
            true
        }.getOrElse { error ->
            Log.e(TAG, "Screen capture start failed: " + error.localizedMessage, error)
            runCatching { if (display.isRecording) display.stopRecord() }
            runCatching { if (display.isStreaming) display.stopStream() }
            rtmpDisplay = null
            _state.value = _state.value.copy(
                isConnecting = false, isStreaming = false, isRecordingLocal = false,
                localRecordingPath = null,
                connectionMessage = "Não foi possível iniciar a captura de tela: " + (error.localizedMessage ?: "erro desconhecido")
            )
            false
        }
    }

    fun stopAll(stoppedReason: String? = null) {
        val origin = Throwable().stackTrace.take(8).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        Log.w(TAG, "stopAll requested reason=${stoppedReason ?: "unspecified"} connecting=${_state.value.isConnecting} streaming=${_state.value.isStreaming} recording=${_state.value.isRecordingLocal} origin=$origin")
        val cam = rtmpCamera2
        val display = rtmpDisplay
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            currentBitrateBps = 0L,
            connectionMessage = "Transmissão encerrada"
        )
        runCatching {
            if (cam?.isRecording == true) cam.stopRecord()
            if (cam?.isStreaming == true) cam.stopStream()
            if (display?.isRecording == true) display.stopRecord()
            if (display?.isStreaming == true) display.stopStream()
        }.onFailure { Log.e(TAG, "Error while stopping RootEncoder resources", it) }
        if (stoppedReason != null) onStreamDisconnected?.invoke(stoppedReason)
    }

    fun release() {
        Log.w(TAG, "release requested")
        stopAll()
        runCatching { rtmpCamera2?.stopPreview() }
        rtmpCamera2 = null
        rtmpDisplay = null
        attachedView = null
        _state.value = LiveStreamTransportState()
    }

    override fun onConnectionStarted(url: String) {
        Log.i(TAG, "RootEncoder callback: onConnectionStarted")
        _state.value = _state.value.copy(
            isConnecting = true,
            isStreaming = false,
            connectionMessage = "Negociando conexão RTMP..."
        )
    }

    override fun onConnectionSuccess() {
        Log.i(TAG, "RootEncoder callback: onConnectionSuccess")
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = true,
            connectionMessage = "Fluxo RTMP conectado ao YouTube"
        )
        onStreamConnected?.invoke()
    }

    override fun onConnectionFailed(reason: String) {
        Log.e(TAG, "RootEncoder callback: onConnectionFailed reason=$reason")
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            localRecordingPath = null,
            currentBitrateBps = 0L,
            connectionMessage = "Falha RTMP: $reason"
        )
        runCatching {
            if (rtmpCamera2?.isStreaming == true) rtmpCamera2?.stopStream()
            if (rtmpCamera2?.isRecording == true) rtmpCamera2?.stopRecord()
            if (rtmpDisplay?.isStreaming == true) rtmpDisplay?.stopStream()
            if (rtmpDisplay?.isRecording == true) rtmpDisplay?.stopRecord()
        }
        onStreamDisconnected?.invoke(reason)
    }

    override fun onNewBitrate(bitrate: Long) {
        _state.value = _state.value.copy(currentBitrateBps = bitrate)
    }

    override fun onDisconnect() {
        Log.w(TAG, "RootEncoder callback: onDisconnect")
        val wasActive = _state.value.isConnecting || _state.value.isStreaming
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            localRecordingPath = null,
            currentBitrateBps = 0L,
            connectionMessage = "Desconectado do servidor RTMP"
        )
        runCatching {
            if (rtmpCamera2?.isRecording == true) rtmpCamera2?.stopRecord()
        }
        if (wasActive) onStreamDisconnected?.invoke(null)
    }

    override fun onAuthError() {
        Log.e(TAG, "RootEncoder callback: onAuthError")
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            localRecordingPath = null,
            connectionMessage = "Erro de autenticação na chave de transmissão"
        )
        runCatching {
            if (rtmpCamera2?.isStreaming == true) rtmpCamera2?.stopStream()
            if (rtmpCamera2?.isRecording == true) rtmpCamera2?.stopRecord()
        }
        onStreamDisconnected?.invoke("Falha de autenticação RTMP")
    }

    override fun onAuthSuccess() {
        _state.value = _state.value.copy(connectionMessage = "Autenticação RTMP validada")
    }

    companion object {
        private const val TAG = "NLiveStreamDiag"
        const val NOTIFICATION_STOP_REASON = "Encerrada pela ação da notificação"
    }
}
