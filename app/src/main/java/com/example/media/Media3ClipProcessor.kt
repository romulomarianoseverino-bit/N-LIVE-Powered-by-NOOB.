package com.example.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.SpannableString
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume

data class ClipExportState(
    val isExporting: Boolean = false,
    val progressPercent: Int = 0,
    val lastOutputPath: String? = null,
    val lastMediaStoreUri: String? = null,
    val statusMessage: String = "Pronto para editar e exportar com Media3"
)

/**
 * Hardware-accelerated, zero-cost video clip processor powered by Jetpack Media3 Transformer.
 * Supports temporal trim, 9:16 vertical crop, burned-in subtitle overlay, and MediaStore export.
 */
class Media3ClipProcessor(private val context: Context) {

    private val _exportState = MutableStateFlow(ClipExportState())
    val exportState: StateFlow<ClipExportState> = _exportState.asStateFlow()

    @OptIn(UnstableApi::class)
    suspend fun exportClip(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        convertToVertical916: Boolean,
        subtitleText: String,
        outputFileName: String
    ): Result<Pair<String, String?>> = withContext(Dispatchers.Main) {
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 1500L)

        val clipsDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "clips")
        if (!clipsDir.exists()) clipsDir.mkdirs()
        val outFile = File(clipsDir, "$outputFileName.mp4")
        if (outFile.exists()) outFile.delete()

        _exportState.value = ClipExportState(
            isExporting = true,
            progressPercent = 2,
            statusMessage = "Iniciando pipeline Media3 Transformer..."
        )

        val clippingConfig = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(safeStart)
            .setEndPositionMs(safeEnd)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .setClippingConfiguration(clippingConfig)
            .build()

        val videoEffects = mutableListOf<Effect>()
        if (convertToVertical916) {
            // Normalized OpenGL NDC crop for centered 9:16 vertical framing from landscape source
            videoEffects.add(Crop(-0.316f, 0.316f, -1.0f, 1.0f))
        }
        if (subtitleText.isNotBlank()) {
            val textOverlay = TextOverlay.createStaticTextOverlay(SpannableString(subtitleText.trim()))
            videoEffects.add(OverlayEffect(ImmutableList.of<TextureOverlay>(textOverlay)))
        }

        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(ImmutableList.of(), ImmutableList.copyOf(videoEffects)))
            .build()

        var completed = false
        val exportResult = suspendCancellableCoroutine<Result<File>> { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        completed = true
                        if (cont.isActive) cont.resume(Result.success(outFile))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        completed = true
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            transformer.start(editedMediaItem, outFile.absolutePath)

            val progressHolder = ProgressHolder()
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val pollRunnable = object : Runnable {
                override fun run() {
                    if (completed || !cont.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        _exportState.value = _exportState.value.copy(
                            progressPercent = progressHolder.progress.coerceIn(5, 95),
                            statusMessage = "Renderizando corte (${progressHolder.progress}%)..."
                        )
                    }
                    handler.postDelayed(this, 250L)
                }
            }
            handler.postDelayed(pollRunnable, 250L)

            cont.invokeOnCancellation {
                handler.removeCallbacks(pollRunnable)
                runCatching { transformer.cancel() }
            }
        }

        if (exportResult.isFailure) {
            val err = exportResult.exceptionOrNull() ?: IllegalStateException("Falha na exportação")
            _exportState.value = ClipExportState(
                isExporting = false,
                progressPercent = 0,
                statusMessage = "Erro Media3: ${err.localizedMessage}"
            )
            return@withContext Result.failure(err)
        }

        val mediaStoreUri = saveFileToGallery(outFile, "$outputFileName.mp4")
        _exportState.value = ClipExportState(
            isExporting = false,
            progressPercent = 100,
            lastOutputPath = outFile.absolutePath,
            lastMediaStoreUri = mediaStoreUri,
            statusMessage = "Corte exportado e salvo no aparelho com sucesso!"
        )
        Result.success(outFile.absolutePath to mediaStoreUri)
    }

    private suspend fun saveFileToGallery(file: File, displayName: String): String? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/LivePulseStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values) ?: return@runCatching null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri.toString()
        }.getOrNull()
    }
}
