package com.lewapcloud.client.util

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object FileFormat {

    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.getDefault())

    fun formatSize(bytes: Long): String = when {
        bytes < 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
        bytes < 1024 * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    /**
     * Server timestamps are ISO-8601 local strings without a timezone
     * (e.g. "2026-12-21T14:03:22.123"); display them as-is in device local
     * time (AGENTS.md §7).
     */
    fun formatDate(isoTimestamp: String): String = try {
        LocalDateTime.parse(isoTimestamp).format(displayFormatter)
    } catch (_: Exception) {
        isoTimestamp
    }
}