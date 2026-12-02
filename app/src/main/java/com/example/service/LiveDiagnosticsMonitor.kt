package com.example.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.example.media.LiveStreamEngine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Temporary, on-device live diagnostics. It records technical state only:
 * no stream keys, OAuth tokens, chat text, microphone samples or screen content.
 */
class LiveDiagnosticsMonitor(
    private val context: Context,
    private val engine: LiveStreamEngine
) {
    private val handler = Handler(Looper.getMainLooper())
    private val events = ArrayDeque<String>()
    private var startedAt = 0L
    private var active = false
    private var lastStreaming: Boolean? = null
    private var lastConnecting: Boolean? = null
    private var lastBitrateWarningAt = 0L
    private var lastSample = "Aguardando início da transmissão"
    private var latestAlert: String? = null
    private var latestAlertLevel: String? = null
    private var lastReport: File? = null

    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val sampler = object : Runnable {
        override fun run() {
            if (!active) return
            sample()
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    @Synchronized
    fun start() {
        if (active) return
        active = true
        startedAt = SystemClock.elapsedRealtime()
        events.clear()
        lastStreaming = null
        lastConnecting = null
        lastBitrateWarningAt = 0L
        latestAlert = null
        latestAlertLevel = null
        addEvent("INFO", "Supervisão técnica iniciada")
        sample()
        handler.removeCallbacks(sampler)
        handler.postDelayed(sampler, SAMPLE_INTERVAL_MS)
    }

    @Synchronized
    fun stop(): File? {
        if (active) {
            sample()
            addEvent("INFO", "Supervisão técnica encerrada")
        }
        active = false
        handler.removeCallbacks(sampler)
        val report = buildReport()
        val directory = File(context.filesDir, "diagnostics").apply { mkdirs() }
        val output = File(directory, "n-live-diagnostico-${System.currentTimeMillis()}.txt")
        return runCatching {
            output.writeText(report, Charsets.UTF_8)
            lastReport = output
            output
        }.getOrNull()
    }

    @Synchronized
    fun summary(): String = lastSample

    @Synchronized
    fun reportText(): String = buildReport()

    @Synchronized
    fun latestReport(): File? = lastReport?.takeIf { it.exists() }

    @Synchronized
    private fun sample() {
        val state = engine.state.value
        val runtime = Runtime.getRuntime()
        val usedMemoryMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMemoryMb = runtime.maxMemory() / (1024L * 1024L)
        val network = networkSummary()
        val streaming = state.isStreaming
        val connecting = state.isConnecting

        if (lastConnecting != null && lastConnecting != connecting) {
            addEvent("INFO", if (connecting) "Conexão RTMP iniciada" else "Etapa de conexão RTMP finalizada")
        }
        if (lastStreaming != null && lastStreaming != streaming) {
            addEvent(if (streaming) "INFO" else "ERRO", if (streaming) "Transmissão confirmada pelo mecanismo" else "Transmissão deixou o estado ativo")
        }
        if (streaming && state.currentBitrateBps <= 0L) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBitrateWarningAt >= BITRATE_WARNING_INTERVAL_MS) {
                addEvent("ATENÇÃO", "Bitrate informado como zero enquanto a transmissão está ativa")
                lastBitrateWarningAt = now
            }
        }
        lastStreaming = streaming
        lastConnecting = connecting

        lastSample = buildString {
            append(if (active) "Supervisão ativa" else "Supervisão pausada")
            append(" • ")
            append(when {
                streaming -> "Transmissão ativa"
                connecting -> "Conectando"
                else -> "Aguardando transmissão"
            })
            append("\nBitrate: ")
            append(if (state.currentBitrateBps > 0L) "${state.currentBitrateBps / 1000} kbps" else "sem leitura")
            append(" • Memória do app: ${usedMemoryMb}/${maxMemoryMb} MB")
            append("\nRede: ")
            append(network)
            append("\nOcorrências registradas: ${events.size}")
            latestAlert?.let { append("\nAlerta $latestAlertLevel: $it") }
        }
    }

    private fun networkSummary(): String {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "indisponível"
        val network = manager.activeNetwork ?: return "sem rede ativa"
        val capabilities = manager.getNetworkCapabilities(network) ?: return "estado desconhecido"
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi conectado"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "rede móvel conectada"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet conectada"
            else -> "rede conectada"
        }
    }

    @Synchronized
    private fun addEvent(level: String, message: String) {
        events.addLast("${clock.format(Date())} [${level}] ${message}")
        if (level == "ERRO" || level == "ATENÇÃO") {
            latestAlert = message
            latestAlertLevel = level
        }
        while (events.size > MAX_EVENTS) events.removeFirst()
    }

    @Synchronized
    private fun buildReport(): String = buildString {
        appendLine("N LIVE — RELATÓRIO TÉCNICO DE SUPERVISÃO")
        appendLine("Gerado em: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
        appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Duração monitorada: ${if (startedAt == 0L) 0L else (SystemClock.elapsedRealtime() - startedAt) / 1000L} segundos")
        appendLine()
        appendLine("ESTADO MAIS RECENTE")
        appendLine(lastSample)
        appendLine()
        appendLine("EVENTOS (mais antigos primeiro)")
        if (events.isEmpty()) appendLine("Nenhum evento registrado.")
        events.forEach { appendLine(it) }
        appendLine()
        appendLine("Privacidade: este relatório não inclui chaves RTMP, tokens OAuth, conteúdo do chat, áudio, vídeo ou captura de tela.")
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 3_000L
        private const val BITRATE_WARNING_INTERVAL_MS = 15_000L
        private const val MAX_EVENTS = 300
    }
}
