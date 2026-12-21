package com.lewapcloud.client.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.apiCall
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads server files to app-private cache and hands them to the OS via
 * FileProvider + ACTION_VIEW (AGENTS.md §7).
 */
@Singleton
class FileOpener @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ApiService,
) {

    suspend fun downloadAndOpen(id: Long, name: String, mimeType: String?): ApiResult<Unit> {
        val download = apiCall { api.downloadFile(id) }
        return when (download) {
            is ApiResult.Success -> {
                val response = download.data
                if (!response.isSuccessful) {
                    ApiResult.Error("Download failed (HTTP ${response.code()})")
                } else {
                    val body = response.body()
                    if (body == null) {
                        ApiResult.Error("Download failed: empty response")
                    } else {
                        val file = writeToCache(body.byteStream(), name)
                        openWithSystem(file, mimeType ?: guessMime(name))
                        ApiResult.Success(Unit)
                    }
                }
            }
            is ApiResult.Error -> download
        }
    }

    private fun writeToCache(input: java.io.InputStream, name: String): File {
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val safeName = name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" }
        val file = File(dir, safeName)
        input.use { source ->
            file.outputStream().use { sink ->
                source.copyTo(sink)
            }
        }
        return file
    }

    private fun openWithSystem(file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // The chooser intent is what actually gets started, so it needs the
        // NEW_TASK flag too (we're calling from a non-Activity context).
        val chooser = Intent.createChooser(viewIntent, "Open with").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "pdf" -> "application/pdf"
            "txt", "md" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}