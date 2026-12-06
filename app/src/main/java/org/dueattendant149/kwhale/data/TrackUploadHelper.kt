package org.dueattendant149.kwhale.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.network.ApiException
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import java.io.File
import java.util.Locale

internal fun validateUploadSize(sizeBytes: Long, maxBytes: Long) {
    if (sizeBytes <= 0L) error("Выбран пустой файл")
    if (maxBytes > 0L && sizeBytes > maxBytes) {
        val sizeMb = String.format(Locale.US, "%.1f", sizeBytes / (1024.0 * 1024.0))
        val limitMb = maxOf(1L, maxBytes / (1024L * 1024L))
        error("Файл слишком большой ($sizeMb МБ). Максимум: $limitMb МБ")
    }
}

/**
 * Copies a document [uri] into a temporary cache file and uploads it via
 * [KwhaleApp.api], updating library and profile state on success.
 */
internal suspend fun uploadAudioTrackFromUri(
    context: Context,
    app: KwhaleApp,
    uri: Uri,
): ApiTrack {
    val resolver = context.contentResolver
    val display = withContext(Dispatchers.IO) {
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')
        ?: "upload.mp3"

    val ext = display.substringAfterLast('.', "mp3")
        .replace(Regex("[^A-Za-z0-9]"), "")
        .ifBlank { "mp3" }
    val mimeType = resolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: mimeForExt(ext)
    val temp = File(context.cacheDir, "upload_${System.currentTimeMillis()}.$ext")
    return try {
        withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Не удалось прочитать файл")
        }
        validateUploadSize(temp.length(), app.maxUploadBytes)
        val uploaded = try {
            app.api.uploadTrack(
                file = temp,
                mimeType = mimeType,
                title = display.substringBeforeLast('.').ifBlank { display },
            )
        } catch (err: ApiException) {
            if (err.statusCode == 413) {
                val limitMb = maxOf(1L, app.maxUploadBytes / (1024L * 1024L))
                throw IllegalStateException("Сервер отклонил файл (413): размер превышает лимит (~$limitMb МБ)", err)
            }
            throw err
        }
        app.library.onTrackUploaded(uploaded)
        app.cache.invalidateProfile()
        uploaded
    } finally {
        temp.delete()
    }
}

private fun mimeForExt(ext: String): String = when (ext.lowercase()) {
    "flac" -> "audio/flac"
    "m4a", "mp4" -> "audio/mp4"
    "ogg", "opus" -> "audio/ogg"
    "wav" -> "audio/wav"
    "aac" -> "audio/aac"
    else -> "audio/mpeg"
}
