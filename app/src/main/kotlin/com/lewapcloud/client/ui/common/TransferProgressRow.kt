package com.lewapcloud.client.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lewapcloud.client.util.DownloadProgress
import com.lewapcloud.client.util.FileFormat

/** "Downloading photo.jpg" or "Downloading photo.jpg (2/5)" for batches. */
fun downloadLabel(progress: DownloadProgress): String =
    if (progress.count > 1) {
        "Downloading ${progress.name} (${progress.current}/${progress.count})"
    } else {
        "Downloading ${progress.name}"
    }

/**
 * Shared progress row for uploads and downloads: label, determinate bar
 * (indeterminate when the total is unknown) and "sent / total" sizes.
 */
@Composable
fun TransferProgressRow(label: String, sentBytes: Long, totalBytes: Long) {
    val fraction = if (totalBytes > 0) {
        (sentBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    } else {
        null
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = { fraction ?: 0f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
        Text(
            if (totalBytes > 0) {
                "${FileFormat.formatSize(sentBytes)} / ${FileFormat.formatSize(totalBytes)}"
            } else {
                FileFormat.formatSize(sentBytes)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}