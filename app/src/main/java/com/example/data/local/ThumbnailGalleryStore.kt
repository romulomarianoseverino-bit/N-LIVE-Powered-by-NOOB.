package com.example.data.local

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ApprovedThumbnailSaveResult(
    val file: File,
    val savedToDeviceGallery: Boolean
)

/**
 * Stores approved thumbnails in persistent app storage and, on Android 10+,
 * publishes a second copy in the public Pictures/N LIVE collection.
 */
object ThumbnailGalleryStore {
    private const val DIRECTORY_NAME = "approved_thumbnails"
    private const val PREFS_NAME = "n_live_approved_thumbnail_media"
    private const val URI_PREFIX = "media_uri_"

    suspend fun saveApproved(context: Context, source: Uri): ApprovedThumbnailSaveResult? =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val resolver = appContext.contentResolver
            val mimeType = resolver.getType(source) ?: return@withContext null
            if (!mimeType.startsWith("image/")) return@withContext null

            val extension = when (mimeType.lowercase()) {
                "image/jpeg", "image/jpg" -> ".jpg"
                "image/png" -> ".png"
                "image/webp" -> ".webp"
                "image/gif" -> ".gif"
                else -> ".img"
            }
            val destination = File(galleryDirectory(appContext), "cover_${UUID.randomUUID()}$extension")

            try {
                val input = resolver.openInputStream(source) ?: return@withContext null
                input.use { stream ->
                    destination.outputStream().use { output -> stream.copyTo(output) }
                }
                if (destination.length() <= 0L) {
                    destination.delete()
                    return@withContext null
                }

                // MediaStore's RELATIVE_PATH and pending-publication flow are available on Android 10+.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, destination.name)
                        put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/N LIVE"
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val mediaUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("O Android não criou o arquivo na galeria pública.")

                    try {
                        val output = resolver.openOutputStream(mediaUri, "w")
                            ?: throw IllegalStateException("Não foi possível gravar a imagem na galeria do aparelho.")
                        output.use { target ->
                            destination.inputStream().use { sourceStream -> sourceStream.copyTo(target) }
                        }
                        val published = ContentValues().apply {
                            put(MediaStore.Images.Media.IS_PENDING, 0)
                        }
                        check(resolver.update(mediaUri, published, null, null) > 0) {
                            "Não foi possível publicar a imagem na galeria do aparelho."
                        }
                        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putString(URI_PREFIX + destination.name, mediaUri.toString())
                            .apply()
                        ApprovedThumbnailSaveResult(destination, savedToDeviceGallery = true)
                    } catch (error: Exception) {
                        runCatching { resolver.delete(mediaUri, null, null) }
                        throw error
                    }
                } else {
                    // Older Android versions keep the durable in-app copy; public gallery export
                    // needs legacy storage permission, which this flow does not request silently.
                    ApprovedThumbnailSaveResult(destination, savedToDeviceGallery = false)
                }
            } catch (_: Exception) {
                destination.delete()
                null
            }
        }

    suspend fun listApproved(context: Context): List<File> = withContext(Dispatchers.IO) {
        galleryDirectory(context).listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun delete(context: Context, fileName: String): Boolean = withContext(Dispatchers.IO) {
        if (fileName.isBlank() || File(fileName).name != fileName) return@withContext false
        val appContext = context.applicationContext
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedUri = preferences.getString(URI_PREFIX + fileName, null)
        val publicCopyDeleted = if (storedUri != null) {
            val uri = Uri.parse(storedUri)
            val deleteCount = runCatching {
                appContext.contentResolver.delete(uri, null, null)
            }.getOrNull()
            val rowStillExists = runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Images.Media._ID),
                    null,
                    null,
                    null
                )?.use { cursor -> cursor.moveToFirst() } ?: true
            }.getOrDefault(true)

            // Do not remove the private approved copy if Android refused to delete
            // the public copy. This keeps the user's approved image recoverable.
            val removed = deleteCount != null && (deleteCount > 0 || !rowStillExists)
            if (removed) preferences.edit().remove(URI_PREFIX + fileName).apply()
            removed
        } else {
            true
        }
        if (!publicCopyDeleted) return@withContext false

        val privateFile = File(galleryDirectory(appContext), fileName)
        val privateCopyDeleted = !privateFile.exists() || privateFile.delete()
        privateCopyDeleted
    }

    private fun galleryDirectory(context: Context): File {
        return File(context.applicationContext.filesDir, DIRECTORY_NAME).apply {
            if (!exists()) mkdirs()
        }
    }
}
