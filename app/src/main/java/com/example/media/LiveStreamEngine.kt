package com.example.media

import android.content.Context
import android.os.Environment
import com.example.domain.model.StreamFormat
import com.pedro.common.ConnectChecker
import com.pedro.library.rtmp.RtmpCamera2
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
        val cam = rtmpCamera2 ?: return false
        val prepared = cam.prepareAudio(128 * 1000, 44_100, true) &&
            cam.prepareVideo(format.width, format.height, 30, bitrateKbps * 1000, 2)
        if (!prepared) {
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

        return runCatching {
            cam.startStream(rtmpUrl)
            _state.value = _state.value.copy(
                isConnecting = true,
                isStreaming = false,
                isRecordingLocal = localPath != null,
                localRecordingPath = localPath,
                connectionMessage = recordingError ?: "Conectando ingestão YouTube RTMP..."
            )
            true
        }.getOrElse { error ->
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

    fun stopAll(stoppedReason: String? = null) {
        val cam = rtmpCamera2
        runCatching {
            if (cam?.isRecording == true) cam.stopRecord()
            if (cam?.isStreaming == true) cam.stopStream()
        }
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            currentBitrateBps = 0L,
            connectionMessage = "Transmissão encerrada"
        )
        if (stoppedReason != null) onStreamDisconnected?.invoke(stoppedReason)
    }

    fun release() {
        stopAll()
        runCatching { rtmpCamera2?.stopPreview() }
        rtmpCamera2 = null
        attachedView = null
        _state.value = LiveStreamTransportState()
    }

    override fun onConnectionStarted(url: String) {
        _state.value = _state.value.copy(
            isConnecting = true,
            isStreaming = false,
            connectionMessage = "Negociando conexão RTMP..."
        )
    }

    override fun onConnectionSuccess() {
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = true,
            connectionMessage = "Fluxo RTMP conectado ao YouTube"
        )
        onStreamConnected?.invoke()
    }

    override fun onConnectionFailed(reason: String) {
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
        }
        onStreamDisconnected?.invoke(reason)
    }

    override fun onNewBitrate(bitrate: Long) {
        _state.value = _state.value.copy(currentBitrateBps = bitrate)
    }

    override fun onDisconnect() {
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
        const val NOTIFICATION_STOP_REASON = "Encerrada pela ação da notificação"
    }
}
