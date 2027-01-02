package com.lewapcloud.client.data.remote

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer

/**
 * Streams a content-URI into the request body without buffering the whole
 * file in memory (uploads can be up to the server's 100 MB limit), and
 * reports progress via [onProgress].
 */
class StreamingRequestBody(
    private val context: Context,
    private val uri: Uri,
    private val contentType: String?,
    private val onProgress: ((Long) -> Unit)? = null,
) : RequestBody() {

    override fun contentType(): MediaType? = contentType?.toMediaTypeOrNull()

    override fun contentLength(): Long =
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L

    override fun writeTo(sink: BufferedSink) {
        val target: BufferedSink = if (onProgress != null) {
            object : ForwardingSink(sink) {
                private var written = 0L
                override fun write(source: Buffer, byteCount: Long) {
                    super.write(source, byteCount)
                    written += byteCount
                    onProgress(written)
                }
            }.buffer()
        } else {
            sink
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw java.io.IOException("Cannot open $uri for reading")
        input.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                target.write(buffer, 0, read)
            }
            target.flush()
        }
    }

    companion object {
        /** Best-effort display name for a content URI. */
        fun displayName(context: Context, uri: Uri): String {
            var cursor: Cursor? = null
            try {
                cursor = context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )
                if (cursor != null && cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            } catch (_: Exception) {
                // fall through to the path-segment fallback
            } finally {
                cursor?.close()
            }
            return uri.lastPathSegment?.substringAfterLast('/') ?: "upload"
        }

        fun mimeType(context: Context, uri: Uri): String =
            context.contentResolver.getType(uri) ?: "application/octet-stream"

        fun size(context: Context, uri: Uri): Long =
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L

        fun asUploadPart(
            context: Context,
            uri: Uri,
            onProgress: ((Long) -> Unit)? = null,
        ): MultipartBody.Part = asUploadPart(context, uri, displayName(context, uri), onProgress)

        /** Same as [asUploadPart] but with an explicit part filename (share
         *  uploads use cached copies whose display name is tracked separately,
         *  and conflict resolution may rename the file before upload). */
        fun asUploadPart(
            context: Context,
            uri: Uri,
            name: String,
            onProgress: ((Long) -> Unit)? = null,
        ): MultipartBody.Part = asUploadPart(context, uri, name, mimeType(context, uri), onProgress)

        /** Same as [asUploadPart] but with an explicit MIME type. Share uploads
         *  must use this: the cached copy is a `file://` URI, and
         *  `ContentResolver.getType()` returns null for those — the real type
         *  was captured from the original content URI at ingest time. */
        fun asUploadPart(
            context: Context,
            uri: Uri,
            name: String,
            mimeType: String?,
            onProgress: ((Long) -> Unit)? = null,
        ): MultipartBody.Part {
            val body = StreamingRequestBody(
                context, uri, mimeType ?: "application/octet-stream", onProgress,
            )
            return MultipartBody.Part.createFormData("file", name, body)
        }
    }
}