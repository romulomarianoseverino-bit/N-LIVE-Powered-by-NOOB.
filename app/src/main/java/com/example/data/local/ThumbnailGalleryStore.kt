package com.example.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Stores user-approved thumbnail files in app-private persistent storage.
 * Files are deliberately kept outside cacheDir so Android does not clear them
 * as temporary data.
 */
object ThumbnailGalleryStore {
    private const val DIRECTORY_NAME = "approved_thumbnails"

    suspend fun saveApproved(context: Context, source: Uri): File? = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val mimeType = resolver.getType(source) ?: return@withContext null
        if (!mimeType.startsWith("image/")) return@withContext null

        val extension = when (mimeType.lowercase()) {
            "image/jpeg", "image/jpg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            else -> ".img"
        }
        val directory = galleryDirectory(context)
        val destination = File(directory, "cover_${UUID.randomUUID()}$extension")

        return@withContext try {
            val input = resolver.openInputStream(source) ?: return@withContext null
            input.use { stream ->
                destination.outputStream().use { output -> stream.copyTo(output) }
            }
            if (destination.length() > 0L) destination else {
                destination.delete()
                null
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
        File(galleryDirectory(context), fileName).delete()
    }

    private fun galleryDirectory(context: Context): File {
        return File(context.applicationContext.filesDir, DIRECTORY_NAME).apply {
            if (!exists()) mkdirs()
        }
    }
}
