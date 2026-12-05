package com.example.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.domain.model.StreamFormat
import com.example.diagnostics.StartupFailureRecorder
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.base.recording.RecordController
import com.pedro.library.generic.GenericStream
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
    val isScreenRecordingArmed: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val isLivePaused: Boolean = false,
    val isPauseSupported: Boolean = false,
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
    private var rtmpDisplay: GenericStream? = null
    private var screenMediaProjection: MediaProjection? = null
    private var screenProjectionCallback: MediaProjection.Callback? = null
    private var screenMixAudioSource: MicrophoneAwareMixAudioSource? = null
    @Volatile private var configuredMicrophoneGain = 0.9f
    @Volatile private var configuredInternalAudioGain = 1f
    private val liveAudioLimiter = PcmPeakLimiter(ceiling = 0.92f)
    private var attachedView: OpenGlView? = null

    private val _state = MutableStateFlow(LiveStreamTransportState())
    val state: StateFlow<LiveStreamTransportState> = _state.asStateFlow()

    var onStreamConnected: (() -> Unit)? = null
    var onStreamDisconnected: ((String?) -> Unit)? = null
    var onMicrophoneLevel: ((Float) -> Unit)? = null

    fun updateAudioMix(microphoneGain: Float) {
        configuredMicrophoneGain = microphoneGain.coerceIn(0f, 1.2f)
        screenMixAudioSource?.let { source ->
            runCatching {
                val paused = _state.value.isLivePaused
                source.microphoneVolume = if (paused) 0f else configuredMicrophoneGain
                // Music gain is applied once by AudioStudioEngine before playback capture.
                source.internalVolume = if (paused) 0f else configuredInternalAudioGain
            }.onFailure { Log.w(TAG, "Could not update live audio mix gain", it) }
        }
    }

    fun currentInternalAudioVolume(): Float = configuredInternalAudioGain

    fun updateInternalAudioVolume(gain: Float) {
        configuredInternalAudioGain = gain.coerceIn(0f, 1f)
        screenMixAudioSource?.let { source ->
            runCatching {
                source.internalVolume = if (_state.value.isLivePaused) 0f else configuredInternalAudioGain
            }.onFailure { Log.w(TAG, "Could not update internal audio gain", it) }
        }
    }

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
        val prepared = cam.prepareAudio(128 * 1000, 44_100, true, true, true) &&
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

    /**
     * Screen capture uses GenericStream because it supports MixAudioSource.
     * On Android 10+, this sends microphone + game/device playback together.
     * Older Android versions fall back to microphone-only audio.
     */
    private fun createScreenStream(
        resultCode: Int,
        resultData: Intent,
        format: StreamFormat,
        bitrateKbps: Int
    ): GenericStream {
        StartupFailureRecorder.stage("createScreenStream_begin format=${format.shortLabel} bitrateKbps=$bitrateKbps")
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        StartupFailureRecorder.stage("media_projection_manager_obtained")
        val projection = manager.getMediaProjection(resultCode, resultData)
            ?: throw IllegalStateException("O Android não autorizou a captura da tela")
        screenMediaProjection = projection
        StartupFailureRecorder.stage("media_projection_created")

        val stream = GenericStream(context, this, NoVideoSource(), MicrophoneSource()).apply {
            // MediaProjection may produce frames only when the display changes.
            getGlInterface().setForceRender(true, 15)
        }
        try {
            StartupFailureRecorder.stage("generic_stream_created")
            check(stream.prepareVideo(
                format.width,
                format.height,
                bitrateKbps * 1000,
                fps = 30,
                iFrameInterval = 2,
                rotation = 0
            )) { "O codificador não aceitou a resolução ${format.width}x${format.height}" }
            StartupFailureRecorder.stage("video_encoder_prepared")
            check(stream.prepareAudio(
                44_100,
                true,
                128_000,
                echoCanceler = true,
                noiseSuppressor = true
            )) { "Não foi possível preparar o microfone" }

            StartupFailureRecorder.stage("audio_encoder_prepared")
            val projectionCallback = object : MediaProjection.Callback() {
                override fun onStop() {
                    val wasLiveActive = _state.value.isConnecting || _state.value.isStreaming
                    runCatching { if (stream.isRecording) stream.stopRecord() }
                    runCatching { if (stream.isStreaming) stream.stopStream() }
                    releaseScreenStream(stream, stopProjection = false)
                    _state.value = _state.value.copy(
                        isPreviewActive = false,
                        isConnecting = false,
                        isStreaming = false,
                        isRecordingLocal = false,
                        isScreenRecordingArmed = false,
                        isRecordingPaused = false,
                        isLivePaused = false,
                        isPauseSupported = false,
                        currentBitrateBps = 0L,
                        localRecordingPath = null,
                        connectionMessage = "Captura de tela interrompida pelo Android ou pelo usuário"
                    )
                    if (wasLiveActive) onStreamDisconnected?.invoke(SCREEN_CAPTURE_STOP_REASON)
                }
            }
            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            screenProjectionCallback = projectionCallback
            StartupFailureRecorder.stage("media_projection_callback_registered")
            stream.changeVideoSource(ScreenSource(context, projection))
            StartupFailureRecorder.stage("screen_video_source_attached")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val mixSource = MicrophoneAwareMixAudioSource(
                    mediaProjection = projection,
                    onMicrophoneRms = { rms -> onMicrophoneLevel?.invoke(rms) }
                ).apply {
                    microphoneVolume = configuredMicrophoneGain
                    // MediaPlayer is the sole music gain stage; do not attenuate playback twice.
                    internalVolume = configuredInternalAudioGain
                    setAudioEffect(object : CustomAudioEffect() {
                        override fun process(pcmBuffer: ByteArray): ByteArray =
                            liveAudioLimiter.process(pcmBuffer)
                    })
                }
                stream.changeAudioSource(mixSource)
                screenMixAudioSource = mixSource
                StartupFailureRecorder.stage("mixed_audio_source_attached")
            } else {
                stream.changeAudioSource(MicrophoneSource())
                screenMixAudioSource = null
                StartupFailureRecorder.stage("microphone_audio_source_attached")
            }
            return stream
        } catch (error: Exception) {
            StartupFailureRecorder.recordException("CREATE_SCREEN_STREAM_EXCEPTION", "Falha em createScreenStream", error)
            StartupFailureRecorder.stage("createScreenStream_exception")
            releaseScreenStream(stream)
            throw error
        }
    }

    private fun releaseScreenStream(stream: GenericStream?, stopProjection: Boolean = true) {
        val projection = screenMediaProjection
        val callback = screenProjectionCallback
        if (callback != null) runCatching { projection?.unregisterCallback(callback) }
        screenProjectionCallback = null
        runCatching { stream?.release() }
        if (stopProjection) runCatching { projection?.stop() }
        screenMediaProjection = null
        if (rtmpDisplay === stream || stream == null) screenMixAudioSource = null
        if (rtmpDisplay === stream) rtmpDisplay = null
    }

    /** Records the Android screen locally without starting an RTMP/YouTube broadcast. */
    /**
     * Requests and prepares screen capture without recording yet. The floating
     * bubble starts the actual MP4 only after the user presses its center button.
     */
    fun prepareScreenRecordingOnly(format: StreamFormat, sessionId: Long, resultCode: Int, resultData: Intent): Boolean {
        StartupFailureRecorder.beginIfInactive("screen_recording")
        StartupFailureRecorder.stage("prepareScreenRecordingOnly_entered")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            StartupFailureRecorder.finish("screen_recording_unsupported_api")
            _state.value = _state.value.copy(connectionMessage = "Gravação de tela exige Android 5.0 ou superior")
            return false
        }
        if (rtmpDisplay?.isStreaming == true || rtmpDisplay?.isRecording == true ||
            _state.value.isRecordingLocal || _state.value.isScreenRecordingArmed
        ) {
            StartupFailureRecorder.finish("screen_recording_already_active")
            _state.value = _state.value.copy(connectionMessage = "Já existe uma captura ou gravação ativa")
            return false
        }

        val display = try {
            createScreenStream(resultCode, resultData, format, 5_000)
        } catch (error: Exception) {
            StartupFailureRecorder.recordException("SCREEN_RECORDING_PREPARE_EXCEPTION", "Preparação da gravação de tela", error)
            StartupFailureRecorder.finish("screen_recording_prepare_failed")
            _state.value = _state.value.copy(connectionMessage = "Não foi possível preparar a captura: ${error.localizedMessage ?: "erro desconhecido"}")
            return false
        }
        rtmpDisplay = display
        return runCatching {
            val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
            check((recDir.exists() || recDir.mkdirs()) && recDir.isDirectory) { "Não foi possível criar a pasta de gravações" }
            val outFile = File(recDir, "screen_${sessionId}_${System.currentTimeMillis()}.mp4")
            StartupFailureRecorder.stage("screen_recording_file_prepared")
            _state.value = _state.value.copy(
                isPreviewActive = false,
                isConnecting = false,
                isStreaming = false,
                isRecordingLocal = false,
                isScreenRecordingArmed = true,
                isRecordingPaused = false,
                localRecordingPath = outFile.absolutePath,
                connectionMessage = "Captura preparada. Toque no botão central da bolinha para iniciar."
            )
            StartupFailureRecorder.finish("screen_recording_armed_waiting_user")
            true
        }.getOrElse { error ->
            StartupFailureRecorder.recordException("SCREEN_RECORDING_PREPARE_EXCEPTION", "Falha ao preparar o arquivo de gravação", error)
            StartupFailureRecorder.finish("screen_recording_prepare_failed")
            releaseScreenStream(display)
            _state.value = _state.value.copy(
                isConnecting = false,
                isStreaming = false,
                isRecordingLocal = false,
                isScreenRecordingArmed = false,
                localRecordingPath = null,
                connectionMessage = "Não foi possível preparar a gravação: ${error.localizedMessage ?: "erro desconhecido"}"
            )
            false
        }
    }

    /** Starts the already-authorized capture after the floating bubble is pressed. */
    fun startPreparedScreenRecordingOnly(): String? {
        if (!_state.value.isScreenRecordingArmed) return null
        val display = rtmpDisplay ?: return null
        val recordingPath = _state.value.localRecordingPath ?: return null
        return runCatching {
            display.startRecord(recordingPath) { status ->
                Log.d(TAG, "Screen-only recording status=$status")
            }
            StartupFailureRecorder.stage("prepared_screen_recording_start_returned isRecording=${display.isRecording}")
            check(display.isRecording) { "O gravador não iniciou" }
            _state.value = _state.value.copy(
                isScreenRecordingArmed = false,
                isRecordingLocal = true,
                isRecordingPaused = false,
                connectionMessage = "Gravação da tela ativa"
            )
            StartupFailureRecorder.finish("screen_recording_started_from_floating_bubble")
            recordingPath
        }.getOrElse { error ->
            StartupFailureRecorder.recordException("SCREEN_RECORDING_START_EXCEPTION", "Falha ao iniciar gravação preparada", error)
            StartupFailureRecorder.finish("screen_recording_start_failed")
            Log.e(TAG, "Prepared screen recording start failed: ${error.localizedMessage}", error)
            releaseScreenStream(display)
            File(recordingPath).delete()
            _state.value = _state.value.copy(
                isConnecting = false,
                isStreaming = false,
                isRecordingLocal = false,
                isScreenRecordingArmed = false,
                isRecordingPaused = false,
                localRecordingPath = null,
                connectionMessage = "Não foi possível iniciar a gravação: ${error.localizedMessage ?: "erro desconhecido"}"
            )
            null
        }
    }

    fun cancelPreparedScreenRecordingOnly(): Boolean {
        if (!_state.value.isScreenRecordingArmed || _state.value.isRecordingLocal) return false
        val display = rtmpDisplay
        val path = _state.value.localRecordingPath
        if (display != null) releaseScreenStream(display)
        if (!path.isNullOrBlank()) File(path).delete()
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            isScreenRecordingArmed = false,
            isRecordingPaused = false,
            localRecordingPath = null,
            connectionMessage = "Preparação da gravação cancelada"
        )
        StartupFailureRecorder.finish("screen_recording_preparation_cancelled")
        return true
    }

    fun pauseLocalRecording(): Boolean {
        return runCatching {
            when {
                rtmpDisplay?.isRecording == true -> rtmpDisplay?.pauseRecord()
                rtmpCamera2?.isRecording == true -> rtmpCamera2?.pauseRecord()
                else -> return false
            }
            _state.value = _state.value.copy(isRecordingPaused = true, connectionMessage = "Gravação pausada")
            true
        }.getOrDefault(false)
    }

    fun resumeLocalRecording(): Boolean {
        return runCatching {
            when {
                rtmpDisplay?.isRecording == true -> rtmpDisplay?.resumeRecord()
                rtmpCamera2?.isRecording == true -> rtmpCamera2?.resumeRecord()
                else -> return false
            }
            _state.value = _state.value.copy(isRecordingPaused = false, connectionMessage = "Gravação em andamento")
            true
        }.getOrDefault(false)
    }

    /**
     * Pauses the outgoing content without disconnecting RTMP. RootEncoder's GL
     * encoder mute keeps the existing MediaProjection/VirtualDisplay alive, avoiding
     * a second VirtualDisplay request when the user resumes on Android 14+.
     * The outgoing audio is silenced until the user resumes.
     */
    fun canPauseLive(): Boolean =
        _state.value.isStreaming && _state.value.isPauseSupported &&
            rtmpDisplay?.isStreaming == true && screenMediaProjection != null

    fun pauseLive(): Boolean {
        val stream = rtmpDisplay ?: return false
        if (!canPauseLive()) return false
        if (_state.value.isLivePaused) return true

        return runCatching {
            setScreenAudioPaused(stream, true)
            stream.getGlInterface().muteVideo()
            _state.value = _state.value.copy(
                isLivePaused = true,
                connectionMessage = "Live conectada; vídeo ocultado e áudio silenciado."
            )
            Log.i(TAG, "Live content paused with encoder video mute; RTMP connection retained")
            true
        }.getOrElse { error ->
            setScreenAudioPaused(stream, false)
            Log.e(TAG, "Could not pause live content", error)
            false
        }
    }

    fun resumeLive(): Boolean {
        val stream = rtmpDisplay ?: return false
        if (!stream.isStreaming || !_state.value.isLivePaused) return false

        return runCatching {
            stream.getGlInterface().unMuteVideo()
            setScreenAudioPaused(stream, false)
            stream.requestKeyframe()
            _state.value = _state.value.copy(
                isLivePaused = false,
                connectionMessage = "Captura de tela e áudio retomados."
            )
            Log.i(TAG, "Live content resumed; screen capture restored")
            true
        }.getOrElse { error ->
            Log.e(TAG, "Could not resume live content", error)
            false
        }
    }

    private fun setScreenAudioPaused(stream: GenericStream, paused: Boolean) {
        // The screen stream uses our microphone-aware source; do not inspect it
        // through GenericStream.audioSource, whose declared type is only AudioSource.
        val mixedSource = screenMixAudioSource
        if (mixedSource != null) {
            mixedSource.microphoneVolume = if (paused) 0f else configuredMicrophoneGain
            mixedSource.internalVolume = if (paused) 0f else configuredInternalAudioGain
            return
        }

        // Keep compatibility with a microphone-only stream if one is attached.
        (stream.audioSource as? MicrophoneSource)?.let { source ->
            source.microphoneVolume = if (paused) 0f else configuredMicrophoneGain
        }
    }

    fun startLocalRecordingWhileStreaming(sessionId: Long): String? {
        val display = rtmpDisplay ?: return null
        if (!display.isStreaming || display.isRecording) return null
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
        if ((!dir.exists() && !dir.mkdirs()) || !dir.isDirectory) return null
        val file = File(dir, "live_screen_${sessionId}_${System.currentTimeMillis()}.mp4")
        return runCatching {
            display.startRecord(file.absolutePath) { status ->
                Log.d(TAG, "Floating screen recording status=$status")
            }
            _state.value = _state.value.copy(isRecordingLocal = true, isRecordingPaused = false, localRecordingPath = file.absolutePath, connectionMessage = "Gravando vídeo da tela durante a live")
            file.absolutePath
        }.onFailure { Log.e(TAG, "Could not start local recording from floating controls", it) }.getOrNull()
    }

    fun stopLocalRecording(): String? {
        val path = _state.value.localRecordingPath
        return runCatching {
            when {
                rtmpDisplay?.isRecording == true -> rtmpDisplay?.stopRecord()
                rtmpCamera2?.isRecording == true -> rtmpCamera2?.stopRecord()
                else -> return null
            }
            val displayStillStreaming = rtmpDisplay?.isStreaming == true
            if (!displayStillStreaming && rtmpDisplay != null) releaseScreenStream(rtmpDisplay)
            _state.value = _state.value.copy(isRecordingLocal = false, isRecordingPaused = false, localRecordingPath = null, connectionMessage = if (displayStillStreaming) "Live ativa; gravação local encerrada" else "Gravação finalizada")
            path
        }.getOrElse { error -> Log.e(TAG, "Could not stop local recording", error); null }
    }

    fun isScreenCaptureStreaming(): Boolean = rtmpDisplay?.isStreaming == true

    private fun publishScreenRecordingToGallery(privatePath: String): String? {
        val source = File(privatePath)
        if (!source.exists() || source.length() <= 0L) {
            Log.e(TAG, "Recording file missing or empty: $privatePath")
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return privatePath
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, source.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/N LIVE")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            resolver.openOutputStream(uri, "w")?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Não foi possível abrir o destino da galeria")
            val completed = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            check(resolver.update(uri, completed, null, null) > 0) { "Não foi possível publicar o vídeo na galeria" }
            uri.toString()
        }.onFailure {
            runCatching { resolver.delete(uri, null, null) }
            Log.e(TAG, "Could not publish screen recording to MediaStore", it)
        }.getOrNull()
    }

    fun stopScreenRecordingOnly(): String? {
        if (_state.value.isScreenRecordingArmed && !_state.value.isRecordingLocal) {
            cancelPreparedScreenRecordingOnly()
            return null
        }
        val display = rtmpDisplay ?: return null
        val privatePath = _state.value.localRecordingPath
        val stopped = runCatching {
            if (display.isRecording) display.stopRecord()
            if (display.isStreaming) display.stopStream()
            true
        }.onFailure { Log.e(TAG, "Screen recording stop failed", it) }.getOrDefault(false)
        releaseScreenStream(display)
        val galleryUri = if (stopped && !privatePath.isNullOrBlank()) {
            publishScreenRecordingToGallery(privatePath)
        } else null
        _state.value = _state.value.copy(isConnecting = false, isStreaming = false, isRecordingLocal = false,
            isScreenRecordingArmed = false, isRecordingPaused = false,
            localRecordingPath = null, currentBitrateBps = 0L,
            connectionMessage = if (galleryUri != null) "Vídeo salvo na galeria: Movies/N LIVE" else "Gravação encerrada; verifique a pasta privada do N LIVE")
        return galleryUri
    }
    /** Starts a real Android MediaProjection screen capture and sends it to RTMP. */
    fun startScreenCaptureAndOptionalRecord(
        rtmpUrl: String, format: StreamFormat, bitrateKbps: Int,
        recordLocally: Boolean, sessionId: Long, resultCode: Int, resultData: Intent
    ): Boolean {
        StartupFailureRecorder.beginIfInactive("live_screen_capture")
        StartupFailureRecorder.stage("startScreenCaptureAndOptionalRecord_entered")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            StartupFailureRecorder.finish("live_capture_unsupported_api")
            _state.value = _state.value.copy(connectionMessage = "Captura de tela exige Android 5.0 ou superior")
            return false
        }
        if (rtmpDisplay?.isStreaming == true || rtmpDisplay?.isRecording == true) {
            StartupFailureRecorder.finish("live_capture_already_active")
            _state.value = _state.value.copy(connectionMessage = "Já existe uma captura de tela ativa")
            return false
        }
        val display = try {
            createScreenStream(resultCode, resultData, format, bitrateKbps)
        } catch (error: Exception) {
            StartupFailureRecorder.recordException("LIVE_CAPTURE_PREPARE_EXCEPTION", "Preparação da captura para live", error)
            StartupFailureRecorder.finish("live_capture_prepare_failed")
            _state.value = _state.value.copy(
                isConnecting = false,
                isStreaming = false,
                connectionMessage = "Não foi possível preparar o áudio/vídeo da tela: ${error.localizedMessage ?: "erro desconhecido"}"
            )
            return false
        }
        rtmpDisplay = display
        return runCatching {

            if (recordLocally) {
                val recDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "recordings")
                if (!recDir.exists()) recDir.mkdirs()
                val outFile = File(recDir, "screen_live_" + sessionId + "_" + System.currentTimeMillis() + ".mp4")
                runCatching {
                    display.startRecord(outFile.absolutePath) { status ->
                        Log.d(TAG, "Live screen recording status=$status")
                    }
                }.onSuccess {
                        _state.value = _state.value.copy(isRecordingLocal = true, localRecordingPath = outFile.absolutePath)
                    }
                    .onFailure { Log.e(TAG, "Local screen recording could not start", it) }
            }
            _state.value = _state.value.copy(
                isPreviewActive = false, isConnecting = true, isStreaming = false,
                isLivePaused = false, isPauseSupported = true,
                connectionMessage = "Capturando a tela do celular e conectando ao YouTube..."
            )
            StartupFailureRecorder.stage("root_encoder_startStream_call")
            display.startStream(rtmpUrl)
            StartupFailureRecorder.finish("live_rtmp_start_requested")
            true
        }.getOrElse { error ->
            StartupFailureRecorder.recordException("LIVE_CAPTURE_START_EXCEPTION", "Falha ao iniciar transmissão de tela", error)
            StartupFailureRecorder.finish("live_capture_start_failed")
            Log.e(TAG, "Screen capture start failed: " + error.localizedMessage, error)
            releaseScreenStream(display)
            _state.value = _state.value.copy(
                isConnecting = false, isStreaming = false, isRecordingLocal = false,
                isScreenRecordingArmed = false,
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
            isScreenRecordingArmed = false,
            isRecordingPaused = false,
            isLivePaused = false,
            isPauseSupported = false,
            currentBitrateBps = 0L,
            connectionMessage = "Transmissão encerrada"
        )
        runCatching {
            if (cam?.isRecording == true) cam.stopRecord()
            if (cam?.isStreaming == true) cam.stopStream()
            if (display?.isRecording == true) display.stopRecord()
            if (display?.isStreaming == true) display.stopStream()
        }.onFailure { Log.e(TAG, "Error while stopping RootEncoder resources", it) }
        releaseScreenStream(display)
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
            isPauseSupported = rtmpDisplay != null && screenMediaProjection != null,
            isLivePaused = false,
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
            isScreenRecordingArmed = false,
            isRecordingPaused = false,
            isLivePaused = false,
            isPauseSupported = false,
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
        if (rtmpDisplay != null) releaseScreenStream(rtmpDisplay)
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
            isScreenRecordingArmed = false,
            isRecordingPaused = false,
            isLivePaused = false,
            isPauseSupported = false,
            localRecordingPath = null,
            currentBitrateBps = 0L,
            connectionMessage = "Desconectado do servidor RTMP"
        )
        runCatching {
            if (rtmpCamera2?.isRecording == true) rtmpCamera2?.stopRecord()
            if (rtmpDisplay?.isRecording == true) rtmpDisplay?.stopRecord()
        }
        if (rtmpDisplay != null) releaseScreenStream(rtmpDisplay)
        if (wasActive) onStreamDisconnected?.invoke(null)
    }

    override fun onAuthError() {
        Log.e(TAG, "RootEncoder callback: onAuthError")
        _state.value = _state.value.copy(
            isConnecting = false,
            isStreaming = false,
            isRecordingLocal = false,
            isRecordingPaused = false,
            isLivePaused = false,
            isPauseSupported = false,
            localRecordingPath = null,
            connectionMessage = "Erro de autenticação na chave de transmissão"
        )
        runCatching {
            if (rtmpCamera2?.isStreaming == true) rtmpCamera2?.stopStream()
            if (rtmpCamera2?.isRecording == true) rtmpCamera2?.stopRecord()
            if (rtmpDisplay?.isStreaming == true) rtmpDisplay?.stopStream()
            if (rtmpDisplay?.isRecording == true) rtmpDisplay?.stopRecord()
        }
        if (rtmpDisplay != null) releaseScreenStream(rtmpDisplay)
        onStreamDisconnected?.invoke("Falha de autenticação RTMP")
    }

    override fun onAuthSuccess() {
        _state.value = _state.value.copy(connectionMessage = "Autenticação RTMP validada")
    }

    companion object {
        private const val TAG = "NLiveStreamDiag"
        const val NOTIFICATION_STOP_REASON = "Encerrada pela ação da notificação"
        const val SCREEN_CAPTURE_STOP_REASON = "Captura de tela interrompida pelo Android ou pelo usuário"
    }
}
