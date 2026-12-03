package com.example.diagnostics

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Temporary startup crash trace for diagnosing screen-capture initialization.
 * The report contains stages and exception traces only; it never records media,
 * stream URLs, OAuth tokens, chat content, or microphone samples.
 */
object StartupFailureRecorder {
    private const val FILE_NAME = "screen-capture-startup-trace.txt"

    @Volatile private var appContext: Context? = null
    @Volatile private var activeOperation: String? = null
    @Volatile private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Synchronized
    fun initialize(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val file = traceFile()
        val previous = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
        val lastBegin = previous.lastIndexOf("OPERATION_BEGIN")
        val lastFinish = previous.lastIndexOf("OPERATION_FINISH")
        if (lastBegin >= 0 && lastBegin > lastFinish) {
            append("PROCESS_RESTART", "O processo foi reiniciado antes de a operação anterior registrar conclusão.")
        }

        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            recordException("UNCAUGHT", "Thread=${thread.name}", error)
            val handler = previousHandler
            if (handler != null) {
                handler.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                System.exit(10)
            }
        }
    }

    @Synchronized
    fun beginIfInactive(operation: String) {
        if (activeOperation != null) return
        activeOperation = operation
        val file = traceFile()
        runCatching {
            file.parentFile?.mkdirs()
            val existing = file.takeIf { it.exists() }?.readText(Charsets.UTF_8).orEmpty()
            val lastBegin = existing.lastIndexOf("OPERATION_BEGIN")
            val lastFinish = existing.lastIndexOf("OPERATION_FINISH")
            // Preserve an interrupted attempt so the next launch cannot erase the evidence.
            if (lastBegin < 0 || lastBegin <= lastFinish) {
                file.writeText(
                    "N LIVE — DIAGNÓSTICO DE INICIALIZAÇÃO\n" +
                        "Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                        "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n",
                    Charsets.UTF_8
                )
            }
        }
        append("OPERATION_BEGIN", operation)
    }

    fun stage(value: String) {
        append("STAGE", value)
    }

    @Synchronized
    fun finish(result: String) {
        append("OPERATION_FINISH", result)
        activeOperation = null
    }

    fun recordException(kind: String, context: String, error: Throwable) {
        val rawStack = StringWriter().also { writer ->
            error.printStackTrace(PrintWriter(writer))
        }.toString()
        val safeStack = rawStack
            .replace(Regex("(?i)rtmps?://[^\\s]+"), "[RTMP_URL_REDACTED]")
            .replace(Regex("(?i)(access_token|refresh_token|id_token|client_secret|stream_key|key)=([^&\\s]+)"), "\$1=[REDACTED]")
        append(kind, "$context\n$safeStack")
    }

    fun reportText(context: Context): String {
        val file = File(context.applicationContext.filesDir, "diagnostics/$FILE_NAME")
        return runCatching { file.readText(Charsets.UTF_8) }
            .getOrDefault("Nenhum rastreamento de inicialização foi registrado.")
    }

    @Synchronized
    private fun append(kind: String, message: String) {
        val file = traceFile()
        runCatching {
            file.parentFile?.mkdirs()
            file.appendText(
                "${timestamp()} [$kind] ${activeOperation ?: "sem operação ativa"}: $message\n",
                Charsets.UTF_8
            )
        }
    }

    private fun traceFile(): File {
        val context = appContext
            ?: throw IllegalStateException("StartupFailureRecorder ainda não foi inicializado")
        return File(context.filesDir, "diagnostics/$FILE_NAME")
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}
