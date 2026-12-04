package com.example.media

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioPlaybackCaptureConfiguration
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RequiresApi
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.audio.MicrophoneManager
import com.pedro.encoder.input.sources.MediaProjectionHandler
import com.pedro.encoder.input.sources.audio.AudioSource

/**
 * Mixes microphone and device playback while measuring microphone-only PCM before mixing.
 * Reuses RootEncoder's two AudioRecord inputs and never opens a second microphone recorder.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal class MicrophoneAwareMixAudioSource(
    mediaProjection: MediaProjection,
    private val onMicrophoneRms: (Float) -> Unit,
    mediaProjectionCallback: MediaProjection.Callback? = null,
    private val microphoneAudioSource: Int = MediaRecorder.AudioSource.DEFAULT
) : AudioSource(), GetMicrophoneData {

    private val microphone = MeteredMicrophoneManager(this, onMicrophoneRms)
    private var preferredDevice: AudioDeviceInfo? = null
    private var handlerThread = HandlerThread(TAG)
    private val projectionCallback = mediaProjectionCallback ?: object : MediaProjection.Callback() {}

    init {
        MediaProjectionHandler.mediaProjection = mediaProjection
    }

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean {
        val created = microphone.createMicrophone(
            microphoneAudioSource, sampleRate, isStereo, echoCanceler, noiseSuppressor
        )
        check(created) { "Não foi possível criar a captura do microfone" }
        return true
    }

    fun setPreferredDevice(deviceInfo: AudioDeviceInfo?): Boolean {
        preferredDevice = deviceInfo
        return microphone.setPreferredDevice(deviceInfo)
    }

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        if (!isRunning()) {
            handlerThread = HandlerThread(TAG)
            handlerThread.start()
            MediaProjectionHandler.mediaProjection?.registerCallback(
                projectionCallback, Handler(handlerThread.looper)
            )
            val config = AudioPlaybackCaptureConfiguration.Builder(MediaProjectionHandler.mediaProjection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val created = microphone.createMixMicrophone(
                microphoneAudioSource, config, sampleRate, isStereo, echoCanceler, noiseSuppressor
            )
            check(created) { "Falha ao criar a captura de áudio misto" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) microphone.setPreferredDevice(preferredDevice)
            microphone.start()
        }
    }

    override fun stop() {
        if (isRunning()) {
            getMicrophoneData = null
            microphone.stop()
            handlerThread.quitSafely()
        }
    }

    override fun isRunning(): Boolean = microphone.isRunning

    override fun release() {
        if (isRunning()) stop()
    }

    override fun inputPCMData(frame: Frame) {
        getMicrophoneData?.inputPCMData(frame)
    }

    fun mute() = microphone.mute()
    fun unMute() = microphone.unMute()
    fun isMuted(): Boolean = microphone.isMuted

    fun setAudioEffect(effect: CustomAudioEffect) = microphone.setCustomAudioEffect(effect)

    var microphoneVolume: Float
        get() = microphone.microphoneVolume
        set(value) { microphone.microphoneVolume = value }

    var internalVolume: Float
        get() = microphone.internalVolume
        set(value) { microphone.internalVolume = value }

    private class MeteredMicrophoneManager(
        callback: GetMicrophoneData,
        private val onMicrophoneRms: (Float) -> Unit
    ) : MicrophoneManager(callback) {

        override fun read(): Frame? {
            val micRecord = audioRecord ?: return null
            val micSize = micRecord.read(pcmBuffer, 0, pcmBuffer.size)
            if (micSize <= 0) return null

            // The VAD meter receives microphone PCM before internal/game audio is mixed in.
            onMicrophoneRms(PcmAudioMetrics.rms16Le(pcmBuffer, micSize))

            // Playback capture can be unavailable for protected apps or can briefly fail.
            // Start every frame with silence so a missing/short device read never reuses
            // stale PCM and never causes the microphone track to be dropped.
            pcmBufferDevice.fill(0)
            val deviceReadSize = minOf(micSize, pcmBufferDevice.size) and -2
            val deviceRecord = audioRecordDevice
            if (deviceRecord != null && deviceReadSize > 0) {
                val internalSize = runCatching {
                    deviceRecord.read(pcmBufferDevice, 0, deviceReadSize)
                }.getOrDefault(-1)
                if (internalSize <= 0) {
                    pcmBufferDevice.fill(0)
                } else {
                    val validInternalBytes = internalSize.coerceIn(0, pcmBufferDevice.size) and -2
                    if (validInternalBytes < pcmBufferDevice.size) {
                        pcmBufferDevice.fill(0, validInternalBytes, pcmBufferDevice.size)
                    }
                }
            }
            if (!PcmAudioMetrics.mix16Le(
                    pcmBuffer, pcmBufferDevice, microphoneVolume, internalVolume, pcmBufferMix
                )
            ) return null

            val output = if (muted) pcmBufferMuted else customAudioEffect.process(pcmBufferMix)
            return Frame(output, 0, micSize, System.nanoTime() / 1_000L)
        }
    }

    private companion object {
        const val TAG = "NLiveMicAwareMix"
    }
}
