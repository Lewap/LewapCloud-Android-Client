package com.lewapcloud.client.ui.share

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.lewapcloud.client.util.FileFormat
import com.lewapcloud.client.ui.files.Crumb

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ShareUploadRoute(
    navController: NavHostController,
    viewModel: ShareUploadViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showNewFolderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // Batch finished: leave the share flow and show the file browser.
    LaunchedEffect(state.finished) {
        if (state.finished) {
            navController.navigate("files") {
                popUpTo("share_upload") { inclusive = true }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopAppBar(title = { Text("Save to LewapCloud") }) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
        ) {
            Text(
                "Choose a location, then save the shared file(s) to your LewapCloud account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            // Target location row.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Location", style = MaterialTheme.typography.labelMedium)
                    Text(
                        state.targetCrumbs.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(onClick = viewModel::openPicker) { Text("Change") }
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(state.files, key = { it.shared.cachedFile.name }) { file ->
                    ShareFileRow(file)
                }
            }

            if (state.files.isEmpty()) {
                Button(
                    onClick = viewModel::dismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Done")
                }
            } else {
                Button(
                    onClick = viewModel::save,
                    enabled = !state.uploading && state.files.any { it.status == ShareFileStatus.PENDING },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.uploading) "Saving…" else "Save")
                }
            }
        }
    }

    if (state.pickerOpen) {
        FolderPickerDialog(
            crumbs = state.targetCrumbs,
            folders = state.pickerFolders,
            loading = state.pickerLoading,
            onOpenFolder = viewModel::pickerOpenFolder,
            onGoUp = viewModel::pickerGoUp,
            onNavigateToCrumb = viewModel::pickerNavigateToCrumb,
            onNewFolder = { showNewFolderDialog = true },
            onSelect = viewModel::selectFolder,
            onDismiss = viewModel::closePicker,
        )
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createFolderInPicker(folderName)
                        showNewFolderDialog = false
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
        )
    }

    state.conflict?.let { conflict ->
        var newName by remember(conflict.fileIndex, conflict.suggestedName) {
            mutableStateOf(conflict.suggestedName)
        }
        AlertDialog(
            onDismissRequest = { /* must choose an action */ },
            title = { Text("File already exists") },
            text = {
                Column {
                    Text(
                        "\"${conflict.originalName}\" already exists in the selected folder.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Save as") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.resolveConflict(ConflictAction.RENAME, newName) },
                ) { Text("Save as this name") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewModel.resolveConflict(ConflictAction.SKIP) }) {
                        Text("Skip")
                    }
                    TextButton(onClick = { viewModel.resolveConflict(ConflictAction.CANCEL) }) {
                        Text("Cancel save", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
    }
}

@Composable
private fun ShareFileRow(file: ShareFileUi) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = iconForMime(file.shared.mimeType),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                file.shared.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                FileFormat.formatSize(file.shared.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (file.status) {
                ShareFileStatus.UPLOADING -> {
                    val fraction = if (file.shared.size > 0) {
                        (file.sentBytes.toFloat() / file.shared.size).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    LinearProgressIndicator(
                        progress = { fraction ?: 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    Text(
                        if (file.shared.size > 0) {
                            "${FileFormat.formatSize(file.sentBytes)} / ${FileFormat.formatSize(file.shared.size)}"
                        } else {
                            FileFormat.formatSize(file.sentBytes)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ShareFileStatus.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.height(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Saved",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ShareFileStatus.SKIPPED -> Text(
                    "Skipped",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ShareFileStatus.FAILED -> Text(
                    file.error ?: "Failed",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                ShareFileStatus.PENDING -> Unit
            }
        }
    }
}

/** Modal folder-tree browser: tap a folder to drill in, crumbs/up to go back. */
@Composable
private fun FolderPickerDialog(
    crumbs: List<Crumb>,
    folders: List<com.lewapcloud.client.data.remote.dto.FileItemDto>,
    loading: Boolean,
    onOpenFolder: (com.lewapcloud.client.data.remote.dto.FileItemDto) -> Unit,
    onGoUp: () -> Unit,
    onNavigateToCrumb: (Int) -> Unit,
    onNewFolder: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose location") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (crumbs.size > 1) {
                        IconButton(onClick = onGoUp) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Up one folder",
                            )
                        }
                    }
                    Text(
                        crumbs.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onNewFolder) {
                        Icon(
                            Icons.Filled.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.height(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("New")
                    }
                }
                HorizontalDivider()
                if (loading) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.CircularProgressIndicator()
                    }
                } else if (folders.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No subfolders — save here or create one",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.height(240.dp)) {
                        items(folders, key = { it.id }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenFolder(folder) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    folder.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSelect) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Select")
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.height(18.dp),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun iconForMime(mimeType: String?) = when {
    mimeType?.startsWith("image/") == true -> Icons.Filled.Image
    mimeType?.startsWith("video/") == true -> Icons.Filled.PlayArrow
    mimeType?.startsWith("audio/") == true -> Icons.Filled.MusicNote
    mimeType == "application/pdf" -> Icons.Filled.PictureAsPdf
    mimeType?.startsWith("text/") == true -> Icons.Filled.Description
    else -> Icons.Filled.InsertDriveFile
}
