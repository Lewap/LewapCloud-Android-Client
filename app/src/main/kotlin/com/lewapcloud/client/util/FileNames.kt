package com.lewapcloud.client.util

/** Strips path separators and blanks the name (server names are already clean; belt and braces). */
internal fun sanitizeFileName(name: String): String =
    name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" }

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