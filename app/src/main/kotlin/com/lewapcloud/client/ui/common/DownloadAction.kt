package com.lewapcloud.client.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.lewapcloud.client.data.remote.dto.FileItemDto

/**
 * Returns a click handler for the "Download" action that transparently
 * requests WRITE_EXTERNAL_STORAGE first on API 26–28 (the legacy save path
 * needs it; API 29+ uses MediaStore and needs no permission). On denial,
 * [onPermissionDenied] is invoked so the caller can explain via snackbar.
 */
@Composable
fun rememberDownloadAction(
    onDownload: (FileItemDto) -> Unit,
    onPermissionDenied: () -> Unit,
): (FileItemDto) -> Unit {
    val context = LocalContext.current
    var pendingItem by remember { mutableStateOf<FileItemDto?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val item = pendingItem
        pendingItem = null
        when {
            item == null -> Unit
            granted -> onDownload(item)
            else -> onPermissionDenied()
        }
    }

    return { item ->
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingItem = item
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            onDownload(item)
        }
    }
}