package com.example.engine

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.domain.model.StreamFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

data class TtsQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val author: String,
    val message: String,
    val originFormat: StreamFormat,
    val includeOriginPrefix: Boolean
)

class SmartTtsManager(context: Context) {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private val queue = ConcurrentLinkedQueue<TtsQueueItem>()
    private val acceptedMessageIds = LinkedHashSet<String>()
    private val acceptedSpeechFingerprints = LinkedHashMap<String, Long>()
    private val acceptedIdsLock = Any()
    private val speechLock = Any()
    private var activeUtteranceId: String? = null

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _currentSpokenText = MutableStateFlow<String?>(null)
    val currentSpokenText: StateFlow<String?> = _currentSpokenText.asStateFlow()

    private val _queueSize = MutableStateFlow(0)
    val queueSize: StateFlow<Int> = _queueSize.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<Voice>>(emptyList())
    val availableVoices: StateFlow<List<Voice>> = _availableVoices.asStateFlow()

    private var rate = 1.05f
    private var pitch = 1.0f
    private var volume = 0.9f
    private var selectedVoiceName = ""
    private var paused = false

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val ptBr = Locale("pt", "BR")
                val langRes = engine.setLanguage(ptBr)
                // N LIVE must never silently fall back to English or European Portuguese.
                // Keep the engine configured for Brazilian Portuguese only.
                if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    android.util.Log.w("NLiveTTS", "Português (Brasil) não está instalado/suportado neste mecanismo TTS.")
                }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val isCurrent = synchronized(speechLock) { utteranceId != null && utteranceId == activeUtteranceId }
                        if (isCurrent) _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        completeUtterance(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        completeUtterance(utteranceId)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        completeUtterance(utteranceId)
                    }
                })
                val voices = runCatching {
                    engine.voices
                        ?.filter {
                            it.locale.language.equals("pt", ignoreCase = true) &&
                                it.locale.country.equals("BR", ignoreCase = true)
                        }
                        ?.sortedBy { it.name }
                        ?: emptyList()
                }.getOrDefault(emptyList())
                _availableVoices.value = voices
                applyConfig(rate, pitch, volume, selectedVoiceName)
                // Never let Android silently use an English or European Portuguese voice.
                _isReady.value = langRes != TextToSpeech.LANG_MISSING_DATA &&
                    langRes != TextToSpeech.LANG_NOT_SUPPORTED && voices.isNotEmpty()
                // Messages may have arrived while Android was still initializing TTS.
                speakNext()
            }
        }
    }

    fun applyConfig(newRate: Float, newPitch: Float, newVolume: Float, voiceName: String) {
        rate = newRate.coerceIn(0.6f, 2.0f)
        pitch = newPitch.coerceIn(0.6f, 1.6f)
        volume = newVolume.coerceIn(0.0f, 1.0f)
        selectedVoiceName = voiceName
        tts?.setSpeechRate(rate)
        tts?.setPitch(pitch)
        if (voiceName.isNotBlank()) {
            _availableVoices.value.firstOrNull {
                it.name == voiceName &&
                    it.locale.language.equals("pt", ignoreCase = true) &&
                    it.locale.country.equals("BR", ignoreCase = true)
            }?.let { v ->
                runCatching { tts?.voice = v }
            }
        }
    }

    fun enqueueMessage(item: TtsQueueItem) {
        // Chat polling and manual approval can race; accept each platform message only once.
        val now = android.os.SystemClock.elapsedRealtime()
        val fingerprint = "${item.author.trim().lowercase(Locale.ROOT)}::${item.message.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")}"
        val accepted = synchronized(acceptedIdsLock) {
            val stale = acceptedSpeechFingerprints.filterValues { now - it > 8_000L }.keys
            stale.forEach { acceptedSpeechFingerprints.remove(it) }
            if (item.id in acceptedMessageIds || (acceptedSpeechFingerprints[fingerprint]?.let { now - it <= 8_000L } == true)) {
                false
            } else {
                acceptedMessageIds.add(item.id)
                acceptedSpeechFingerprints[fingerprint] = now
                while (acceptedMessageIds.size > 500) {
                    acceptedMessageIds.remove(acceptedMessageIds.first())
                }
                while (acceptedSpeechFingerprints.size > 200) {
                    acceptedSpeechFingerprints.remove(acceptedSpeechFingerprints.keys.first())
                }
                true
            }
        }
        if (!accepted) return
        if (queue.size >= 25) queue.poll()
        queue.offer(item)
        _queueSize.value = queue.size
        speakNext()
    }

    fun speakPreview(text: String = "Esta é a voz selecionada para o N LIVE.") {
        val engine = tts ?: return
        if (!_isReady.value) return
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        val previewId = "n_live_voice_preview_${UUID.randomUUID()}"
        _currentSpokenText.value = text
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, previewId)
    }

    fun speakTestSample(originFormat: StreamFormat) {
        enqueueMessage(
            TtsQueueItem(
                author = "LivePulse",
                message = "Teste de leitura inteligente com identificação de transmissão.",
                originFormat = originFormat,
                includeOriginPrefix = true
            )
        )
    }

    fun skipCurrent() {
        synchronized(speechLock) { activeUtteranceId = null }
        tts?.stop()
        _isSpeaking.value = false
        _currentSpokenText.value = null
        if (!paused) speakNext()
    }

    fun togglePause(): Boolean {
        paused = !paused
        if (paused) {
            synchronized(speechLock) { activeUtteranceId = null }
            tts?.stop()
            _isSpeaking.value = false
            _currentSpokenText.value = null
        } else {
            speakNext()
        }
        return paused
    }

    fun clearQueue() {
        queue.clear()
        _queueSize.value = 0
        synchronized(speechLock) { activeUtteranceId = null }
        tts?.stop()
        _isSpeaking.value = false
        _currentSpokenText.value = null
    }

    private fun completeUtterance(utteranceId: String?) {
        val completed = synchronized(speechLock) {
            if (utteranceId == null || utteranceId != activeUtteranceId) {
                false
            } else {
                activeUtteranceId = null
                true
            }
        }
        if (!completed) return
        _isSpeaking.value = false
        _currentSpokenText.value = null
        if (!paused) speakNext()
    }

    private fun speakNext() {
        val engine = tts ?: return
        val next = synchronized(speechLock) {
            if (!_isReady.value || paused || activeUtteranceId != null) {
                null
            } else {
                queue.poll()?.also { activeUtteranceId = it.id }
            }
        } ?: return
        _queueSize.value = queue.size

        // Only one utterance can own the speech engine at a time. This avoids
        // QUEUE_FLUSH racing with delayed Android onStart/onDone callbacks.
        val cleanAuthor = next.author.trim().trimStart('@').trim()
        val spoken = if (cleanAuthor.isBlank()) next.message.trim() else "@$cleanAuthor falou: ${next.message.trim()}"
        _currentSpokenText.value = spoken
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        val result = runCatching {
            engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, params, next.id)
        }.getOrDefault(TextToSpeech.ERROR)
        if (result == TextToSpeech.ERROR) completeUtterance(next.id)
    }

    fun release() {
        queue.clear()
        synchronized(speechLock) { activeUtteranceId = null }
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
