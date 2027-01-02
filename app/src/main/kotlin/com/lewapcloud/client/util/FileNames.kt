package com.lewapcloud.client.util

/** Strips path separators and blanks the name (server names are already clean; belt and braces). */
internal fun sanitizeFileName(name: String): String =
    name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" }

/**
 * The MIME type to act on for a server file: the value recorded at upload
 * time, with blank or generic `application/octet-stream` treated as
 * "unspecified" so the file extension gets a chance to identify it. Mirrors
 * the server's own fallback in `FileController.resolveMediaType` (used for
 * previews), so icons, opening and Downloads all agree with the web GUI.
 */
internal fun effectiveMime(mimeType: String?, name: String): String =
    mimeType?.takeIf {
        it.isNotBlank() && !it.equals("application/octet-stream", ignoreCase = true)
    } ?: guessMime(name)

/** Best-effort MIME type from the file extension (AGENTS.md §7). */
internal fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        "json", "xml" -> "application/xml"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}