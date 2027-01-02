package com.lewapcloud.client.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiErrorMessage
import com.lewapcloud.client.data.remote.dto.FileItemDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Progress of one in-flight download (UI state, mirrors UploadProgress).
 * [current]/[count] identify the item within a multi-file batch (1-based).
 */
data class DownloadProgress(
    val name: String,
    val sentBytes: Long,
    val totalBytes: Long,
    val current: Int = 1,
    val count: Int = 1,
)

/**
 * Saves a server file to the device's public Downloads folder (AGENTS.md §7).
 *
 * - API 29+: [MediaStore.Downloads] with `IS_PENDING` — no permission needed,
 *   the OS resolves duplicate names automatically ("file (1).jpg").
 * - API 26–28: legacy public Downloads directory + a MediaStore row so the
 *   file shows up in the Downloads UI; requires WRITE_EXTERNAL_STORAGE
 *   (the UI requests it at runtime before calling [download]).
 */
@Singleton
class FileDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ApiService,
) {

    /**
     * Downloads [item] and saves it to the Downloads folder, reporting progress
     * via [onProgress] (bytes sent so far, total — total may be -1 if unknown).
     * Folders must be filtered out by the caller.
     */
    suspend fun download(
        item: FileItemDto,
        onProgress: (sent: Long, total: Long) -> Unit,
    ): ApiResult<Unit> {
        val response = api.downloadFile(item.id)
        if (!response.isSuccessful) {
            return ApiResult.Error(
                apiErrorMessage(response.errorBody()?.string(), "Download failed (HTTP ${response.code()})")
            )
        }
        val body = response.body() ?: return ApiResult.Error("Download failed: empty response")
        val name = sanitizeFileName(item.name)
        val mime = effectiveMime(item.mimeType, name)
        val total = item.size.takeIf { it > 0 }
            ?: response.raw().body?.contentLength()?.takeIf { it > 0 }
            ?: -1L
        return withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeToMediaStore(body.byteStream(), name, mime, total, onProgress)
            } else {
                writeToLegacyDownloads(body.byteStream(), name, mime, total, onProgress)
            }
        }
    }

    // --- API 29+ ---

    private fun writeToMediaStore(
        input: InputStream,
        name: String,
        mime: String,
        total: Long,
        onProgress: (Long, Long) -> Unit,
    ): ApiResult<Unit> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return ApiResult.Error("Could not create the download entry")
        return try {
            val sink = resolver.openOutputStream(uri)
                ?: error("Cannot open output stream for $uri")
            sink.use { copyWithProgress(input, it, total, onProgress) }
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
            ApiResult.Success(Unit)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            ApiResult.Error("Download failed: ${e.message ?: "write error"}")
        }
    }

    // --- API 26–28 ---

    @Suppress("DEPRECATION")
    private fun writeToLegacyDownloads(
        input: InputStream,
        name: String,
        mime: String,
        total: Long,
        onProgress: (Long, Long) -> Unit,
    ): ApiResult<Unit> {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) {
            return ApiResult.Error("Download folder is not available")
        }
        val target = uniqueFile(dir, name)
        return try {
            target.outputStream().use { copyWithProgress(input, it, total, onProgress) }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, target.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.DATA, target.absolutePath)
            }
            context.contentResolver.insert(
                MediaStore.Files.getContentUri("external"), values
            )
            ApiResult.Success(Unit)
        } catch (e: Exception) {
            target.delete()
            ApiResult.Error("Download failed: ${e.message ?: "write error"}")
        }
    }

    /** "photo.jpg" → "photo (1).jpg" when a file with that name already exists. */
    private fun uniqueFile(dir: File, name: String): File {
        if (!File(dir, name).exists()) return File(dir, name)
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext"
            val file = File(dir, candidate)
            if (!file.exists()) return file
            i++
        }
    }

    private fun copyWithProgress(
        source: InputStream,
        sink: OutputStream,
        total: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val buffer = ByteArray(16 * 1024)
        var sent = 0L
        var lastUpdate = 0L
        while (true) {
            val read = source.read(buffer)
            if (read == -1) break
            sink.write(buffer, 0, read)
            sent += read
            val now = System.currentTimeMillis()
            // Throttle UI updates to ~10/s, but always report the final byte count.
            if (now - lastUpdate >= 100) {
                onProgress(sent, total)
                lastUpdate = now
            }
        }
        onProgress(sent, total)
    }
}