package com.lewapcloud.client.data.local

import android.content.Context
import android.content.Intent
import com.lewapcloud.client.ui.files.MAX_UPLOAD_BYTES
import com.lewapcloud.client.util.effectiveMime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A file received via ACTION_SEND / ACTION_SEND_MULTIPLE, already copied into
 * the app's private cache. The copy is made immediately on ingest because the
 * content-URI grant from the share intent is not guaranteed to survive process
 * death (and the user may need to log in before the upload can start).
 */
data class SharedFile(
    val cachedFile: File,
    val displayName: String,
    val mimeType: String,
    val size: Long,
)

/**
 * Captures files shared into the app and holds them until the upload flow
 * consumes them. Incoming intents are stored verbatim ([storeIntent]) and
 * copied to cache asynchronously during splash ([ingestPending]).
 */
@Singleton
class ShareInbox @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class PendingIntent(val action: String, val uris: List<String>)

    private var storedIntent: PendingIntent? = null

    private val _pending = MutableStateFlow<List<SharedFile>>(emptyList())
    val pending: StateFlow<List<SharedFile>> = _pending.asStateFlow()

    /** Names of shared files that could not be ingested (too large / unreadable). */
    private val _skipped = MutableStateFlow<List<String>>(emptyList())
    val skipped: StateFlow<List<String>> = _skipped.asStateFlow()

    private val inboxDir: File
        get() = File(context.cacheDir, "share-inbox").apply { mkdirs() }

    /** True when a share intent is waiting to be ingested. */
    val hasStoredIntent: Boolean get() = storedIntent != null

    /** Called from MainActivity.onCreate — cheap, no IO. */
    fun storeIntent(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_SEND ->
                intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                    ?.let { listOf(it) } ?: emptyList()
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                    ?: arrayListOf()
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        // Callers only pass SEND/SEND_MULTIPLE intents, so action is non-null here.
        storedIntent = PendingIntent(intent.action!!, uris.map { it.toString() })
    }

    /**
     * Copies every URI of the stored intent into the cache. Purges stale
     * files from previous runs first. Files larger than the server limit are
     * skipped. Must be called before the UI routes to the share-upload screen.
     */
    suspend fun ingestPending() = withContext(Dispatchers.IO) {
        val pendingIntent = storedIntent ?: return@withContext
        storedIntent = null
        purgeCache()
        val ingested = pendingIntent.uris
            .map { android.net.Uri.parse(it) }
            .mapNotNull { uri -> copyToCache(uri) }
        _pending.value = ingested
    }

    /** Deletes cached copies and clears the pending list (after upload/cancel). */
    fun clear() {
        purgeCache()
        _pending.value = emptyList()
        _skipped.value = emptyList()
    }

    private fun copyToCache(uri: android.net.Uri): SharedFile? {
        val resolver = context.contentResolver
        val name = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "upload"
        val size = querySize(uri)
        if (size > MAX_UPLOAD_BYTES) {
            _skipped.value = _skipped.value + name
            return null
        }
        val target = File(inboxDir, "${System.nanoTime()}_$name")
        val copied = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Cannot open $uri")
            // Providers sometimes report no type (or a generic one); fall back
            // to the extension so the upload carries a usable MIME type.
            SharedFile(target, name, effectiveMime(resolver.getType(uri), name), target.length())
        }.getOrNull()
        if (copied == null) {
            target.delete()
            _skipped.value = _skipped.value + name
        }
        return copied
    }

    private fun queryDisplayName(uri: android.net.Uri): String? {
        var cursor: android.database.Cursor? = null
        try {
            cursor = context.contentResolver.query(
                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        } catch (_: Exception) {
            // fall through
        } finally {
            cursor?.close()
        }
        return null
    }

    private fun querySize(uri: android.net.Uri): Long =
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L

    private fun purgeCache() {
        inboxDir.listFiles()?.forEach { it.delete() }
    }
}
