package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.SystemClock
import com.example.domain.model.AudioControlMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class AudioEngineState(
    val mode: AudioControlMode = AudioControlMode.AUTOMATIC,
    val micCaptureActive: Boolean = false,
    val micGain: Float = 0.9f,
    val musicTargetGain: Float = 0.65f,
    val effectiveMusicGain: Float = 0.65f,
    val duckingFloor: Float = 0f,
    val vadSensitivity: Float = 0.55f,
    val micLevelNormalized: Float = 0f,
    val musicLevelNormalized: Float = 0f,
    val isSpeechDetected: Boolean = false,
    val isDuckingActive: Boolean = false,
    val assistedRecommendation: String? = null,
    val musicTrackName: String = "Nenhuma faixa selecionada",
    val isMusicPlaying: Boolean = false,
    val musicDurationMs: Int = 0,
    val musicPositionMs: Int = 0,
    val statusNote: String = "Pronto — selecione uma faixa local e ative o microfone"
)

/**
 * Controls microphone capture, on-device Voice Activity Detection (VAD), local music playback,
 * and smooth exponential ducking across Automatic, Assisted, and Manual modes.
 * Uses MediaRecorder.AudioSource.MIC consistently with Samsung ErrorDisconnected recovery.
 */
class AudioStudioEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var micJob: Job? = null
    private var mixerLoopJob: Job? = null

    private var audioRecord: AudioRecord? = null
    private var mediaPlayer: MediaPlayer? = null

    private val _state = MutableStateFlow(AudioEngineState())
    val state: StateFlow<AudioEngineState> = _state.asStateFlow()

    var onVoicePeakDetected: ((Float) -> Unit)? = null

    private var lastSpeechTimeMs = 0L
    private var lastVoicePeakEventMs = 0L
    private var smoothedMusicGain = 0.65f
    private var assistedDuckApproved = false
    @Volatile private var externalSpeechActive = false
    @Volatile private var liveCaptureActive = false
    @Volatile private var liveVoiceActive = false
    @Volatile private var liveSpeechActive = false
    @Volatile private var liveMicLevelNormalized = 0f
    @Volatile private var lastLiveSpeechTimeMs = 0L

    init {
        startMixerEnvelopeLoop()
    }

    fun updatePreferences(
        mode: AudioControlMode,
        micGain: Float,
        musicTargetGain: Float,
        duckingFloor: Float,
        vadSensitivity: Float
    ) {
        val current = _state.value
        _state.value = current.copy(
            mode = mode,
            micGain = micGain.coerceIn(0f, 1.2f),
            musicTargetGain = musicTargetGain.coerceIn(0f, 1f),
            duckingFloor = duckingFloor.coerceIn(0f, 0.8f),
            vadSensitivity = vadSensitivity.coerceIn(0.15f, 0.95f)
        )
    }

    fun setMode(mode: AudioControlMode) {
        assistedDuckApproved = false
        _state.value = _state.value.copy(
            mode = mode,
            assistedRecommendation = null
        )
    }

    fun setManualMicVolume(value: Float) {
        _state.value = _state.value.copy(micGain = value.coerceIn(0f, 1.2f))
    }

    fun setManualMusicVolume(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        // The volume fader changes only the music level. It must not silently
        // switch the selected control mode to MANUAL, because that would disable
        // automatic/assisted ducking while the operator is speaking.
        _state.value = _state.value.copy(
            musicTargetGain = clamped,
            effectiveMusicGain = if (_state.value.mode == AudioControlMode.MANUAL) clamped else _state.value.effectiveMusicGain
        )
        if (_state.value.mode == AudioControlMode.MANUAL) {
            smoothedMusicGain = clamped
            applyPlayerVolume(clamped)
        }
    }

    /** Marks app-generated speech (for example chat TTS) so the studio music ducks too. */
    fun setExternalSpeechActive(active: Boolean) {
        externalSpeechActive = active
    }

    fun approveAssistedDucking(approve: Boolean) {
        assistedDuckApproved = approve
        _state.value = _state.value.copy(
            assistedRecommendation = if (approve) "Ducking assistido aplicado" else "Sugestão ignorada neste trecho"
        )
    }

    /** The RTMP mixer owns the microphone during a screen-capture session. */
    fun setLiveCaptureActive(active: Boolean) {
        liveCaptureActive = active
        if (active) {
            stopMicMonitoring()
            liveVoiceActive = false
            liveSpeechActive = false
            liveMicLevelNormalized = 0f
            lastLiveSpeechTimeMs = 0L
        } else {
            liveVoiceActive = false
            liveSpeechActive = false
            liveMicLevelNormalized = 0f
            lastLiveSpeechTimeMs = 0L
            _state.value = _state.value.copy(
                micLevelNormalized = 0f,
                isSpeechDetected = false
            )
        }
    }

    /** VAD from the microphone already mixed into RTMP; does not open another recorder. */
    fun updateLiveMicrophoneLevel(rmsAmplitude: Float) {
        val rms = rmsAmplitude.coerceIn(0f, 1f)
        val db = if (rms > 0.00003f) 20.0 * log10(rms.toDouble()) else -90.0
        val normalized = ((db + 55.0) / 55.0).toFloat().coerceIn(0f, 1f)
        val threshold = (1.0f - (_state.value.vadSensitivity * 0.65f)) * 0.45f
        val now = SystemClock.elapsedRealtime()
        if (normalized >= threshold) lastLiveSpeechTimeMs = now
        liveSpeechActive = (now - lastLiveSpeechTimeMs) < 850L
        liveMicLevelNormalized = normalized
        liveVoiceActive = liveSpeechActive
    }

    @SuppressLint("MissingPermission")
    fun startMicMonitoring(): Boolean {
        if (liveCaptureActive) {
            _state.value = _state.value.copy(micCaptureActive = false, statusNote = "Durante a live, o microfone é capturado pelo mixer único da transmissão")
            return false
        }
        if (micJob?.isActive == true) return true
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        micJob = scope.launch(Dispatchers.IO) {
            var retries = 0
            while (isActive) {
                val recorder = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }.getOrNull()

                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder?.release()
                    _state.value = _state.value.copy(
                        micCaptureActive = false,
                        statusNote = "Permissão de microfone necessária ou áudio ocupado"
                    )
                    return@launch
                }

                audioRecord = recorder
                runCatching { recorder.startRecording() }
                _state.value = _state.value.copy(
                    micCaptureActive = true,
                    statusNote = "Monitoramento de microfone e VAD ativos"
                )

                val buffer = ShortArray(1024)
                var disconnected = false
                while (isActive && !disconnected) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        retries = 0
                        processMicFrame(buffer, read)
                    } else if (read == AudioRecord.ERROR_DEAD_OBJECT || read == AudioRecord.ERROR_INVALID_OPERATION) {
                        // Samsung AudioPolicyManager ErrorDisconnected mitigation: release and debounce 120ms
                        disconnected = true
                    }
                }

                runCatching {
                    recorder.stop()
                    recorder.release()
                }
                audioRecord = null
                if (!isActive) break
                retries++
                if (retries > 5) {
                    _state.value = _state.value.copy(
                        micCaptureActive = false,
                        statusNote = "Captura pausada após falha de hardware de áudio"
                    )
                    break
                }
                delay(120L)
            }
        }
        return true
    }

    fun stopMicMonitoring() {
        micJob?.cancel()
        micJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        _state.value = _state.value.copy(
            micCaptureActive = false,
            micLevelNormalized = 0f,
            isSpeechDetected = false,
            statusNote = "Monitoramento de microfone parado"
        )
    }

    fun loadMusicTrack(uri: Uri, displayName: String) {
        stopMusicTrack()
        runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                prepare()
            }
            mediaPlayer = player
            val gain = _state.value.effectiveMusicGain
            player.setVolume(gain, gain)
            _state.value = _state.value.copy(
                musicTrackName = displayName,
                musicDurationMs = player.duration,
                musicPositionMs = 0,
                isMusicPlaying = false,
                statusNote = "Faixa carregada no estúdio: $displayName"
            )
        }.onFailure { err ->
            _state.value = _state.value.copy(
                statusNote = "Erro ao abrir faixa de áudio: ${err.localizedMessage}"
            )
        }
    }

    fun toggleMusicPlayback() {
        val player = mediaPlayer ?: return
        if (player.isPlaying) {
            player.pause()
            _state.value = _state.value.copy(isMusicPlaying = false, musicLevelNormalized = 0f)
        } else {
            player.start()
            _state.value = _state.value.copy(isMusicPlaying = true)
        }
    }

    fun stopMusicTrack() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _state.value = _state.value.copy(
            isMusicPlaying = false,
            musicPositionMs = 0,
            musicLevelNormalized = 0f
        )
    }

    private fun processMicFrame(buffer: ShortArray, count: Int) {
        var sumSq = 0.0
        var zeroCrossings = 0
        val gain = _state.value.micGain
        for (i in 0 until count) {
            val sample = (buffer[i] * gain).coerceIn(-32768f, 32767f)
            sumSq += sample * sample
            if (i > 0 && ((buffer[i] >= 0 && buffer[i - 1] < 0) || (buffer[i] < 0 && buffer[i - 1] >= 0))) {
                zeroCrossings++
            }
        }
        val rms = sqrt(sumSq / count)
        val db = if (rms > 1.0) 20.0 * log10(rms / 32767.0) else -60.0
        val normalized = ((db + 55.0) / 55.0).toFloat().coerceIn(0f, 1f)
        val zcrRatio = zeroCrossings.toFloat() / count

        // Speech typically shows steady RMS above threshold and moderate zero-crossing ratio
        val vadTriggerLevel = 1.0f - (_state.value.vadSensitivity * 0.65f) // ~0.38..0.85
        val now = SystemClock.elapsedRealtime()
        val speechFrame = normalized >= (vadTriggerLevel * 0.45f) && zcrRatio in 0.02f..0.45f
        if (speechFrame) {
            lastSpeechTimeMs = now
        }
        val speechActive = speechFrame || (now - lastSpeechTimeMs) < 850L

        if (normalized > 0.84f && now - lastVoicePeakEventMs > 20_000L) {
            lastVoicePeakEventMs = now
            onVoicePeakDetected?.invoke(normalized)
        }

        _state.value = _state.value.copy(
            micLevelNormalized = normalized,
            isSpeechDetected = speechActive
        )
    }

    private fun startMixerEnvelopeLoop() {
        mixerLoopJob = scope.launch {
            while (isActive) {
                val cur = _state.value
                val targetMusic = cur.musicTargetGain
                val ttsSpeechActive = externalSpeechActive
                val shouldDuck = when (cur.mode) {
                    AudioControlMode.AUTOMATIC -> cur.isSpeechDetected || liveVoiceActive || ttsSpeechActive
                    AudioControlMode.ASSISTED -> ((cur.isSpeechDetected || liveVoiceActive) && assistedDuckApproved) || ttsSpeechActive
                    AudioControlMode.MANUAL -> false
                }
                val desiredGain = if (shouldDuck) {
                    targetMusic * cur.duckingFloor
                } else {
                    targetMusic
                }
                // Smooth attack (0.22 step) and smooth release (0.08 step) to avoid abrupt jumps or spikes
                val alpha = if (desiredGain < smoothedMusicGain) 0.22f else 0.08f
                smoothedMusicGain += (desiredGain - smoothedMusicGain) * alpha
                if (abs(desiredGain - smoothedMusicGain) < 0.005f) {
                    smoothedMusicGain = desiredGain
                }

                applyPlayerVolume(smoothedMusicGain)

                val assistedMsg = if (cur.mode == AudioControlMode.ASSISTED && cur.isSpeechDetected && !assistedDuckApproved && cur.isMusicPlaying) {
                    "Fala detectada: reduzir música para ${(cur.duckingFloor * 100).toInt()}%?"
                } else if (cur.mode != AudioControlMode.ASSISTED) {
                    null
                } else cur.assistedRecommendation

                val player = mediaPlayer
                val pos = if (player != null && cur.isMusicPlaying) runCatching { player.currentPosition }.getOrDefault(0) else cur.musicPositionMs
                val visualMusicLevel = if (cur.isMusicPlaying) (smoothedMusicGain * 0.85f) else 0f

                _state.value = cur.copy(
                    effectiveMusicGain = smoothedMusicGain,
                    isDuckingActive = shouldDuck,
                    assistedRecommendation = assistedMsg,
                    musicPositionMs = pos,
                    musicLevelNormalized = visualMusicLevel,
                    // During screen capture, use the microphone meter measured by
                    // the RTMP mix source; the separate AudioRecord monitor is stopped.
                    micLevelNormalized = if (liveCaptureActive) liveMicLevelNormalized else cur.micLevelNormalized,
                    isSpeechDetected = if (liveCaptureActive) liveSpeechActive else cur.isSpeechDetected
                )
                delay(40L)
            }
        }
    }

    private fun applyPlayerVolume(gain: Float) {
        val g = gain.coerceIn(0f, 1f)
        runCatching { mediaPlayer?.setVolume(g, g) }
    }

    fun release() {
        mixerLoopJob?.cancel()
        liveCaptureActive = false
        liveVoiceActive = false
        stopMicMonitoring()
        stopMusicTrack()
    }
}
