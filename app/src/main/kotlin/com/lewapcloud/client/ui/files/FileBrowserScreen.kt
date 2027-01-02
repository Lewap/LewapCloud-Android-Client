package com.lewapcloud.client.ui.files

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.ui.common.StoragePhotosSwitcher
import com.lewapcloud.client.ui.common.TransferProgressRow
import com.lewapcloud.client.ui.common.downloadLabel
import com.lewapcloud.client.ui.common.rememberDownloadAction
import com.lewapcloud.client.util.FileFormat
import com.lewapcloud.client.util.effectiveMime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserRoute(
    navController: NavHostController,
    viewModel: FileBrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Dialog state: which file the rename/delete dialogs target.
    var renameTarget by remember { mutableStateOf<FileItemDto?>(null) }
    var deleteTarget by remember { mutableStateOf<FileItemDto?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.upload(uri)
    }

    // Handles the WRITE_EXTERNAL_STORAGE request on API 26–28 before saving.
    val downloadAction = rememberDownloadAction(
        onDownload = viewModel::downloadAll,
        onPermissionDenied = {
            viewModel.showMessage("Storage permission is required to save downloads")
        },
    )

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // In selection mode the system back button exits selection instead of navigating.
    BackHandler(enabled = state.selectionMode) { viewModel.clearSelection() }

    // System back pops the folder stack instead of exiting the app.
    BackHandler(enabled = !state.selectionMode && state.canGoUp) { viewModel.goUp() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (state.selectionMode) {
                TopAppBar(
                    title = { Text("${state.selection.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Exit selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.selectAllFiles() }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(
                            onClick = { downloadAction(state.selectedFiles) },
                            enabled = state.selectedFiles.isNotEmpty() && state.downloadProgress == null,
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Download selected")
                        }
                    },
                )
            } else {
                TopAppBar(
                    // No title: the Storage|Photos switcher identifies the
                    // mode and the breadcrumb row below shows the folder path.
                    title = {},
                    navigationIcon = {
                        // The switcher lives in the navigationIcon slot so it stays
                        // anchored on the left — the same position it has on the
                        // Photos screen. The back button sits to its left when
                        // available.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.canGoUp) {
                                IconButton(onClick = { viewModel.goUp() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up one folder")
                                }
                            }
                            StoragePhotosSwitcher(
                                photosSelected = false,
                                onStorageClick = { /* already here */ },
                                onPhotosClick = { navController.navigate("photos") },
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { navController.navigate("search") }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { navController.navigate("settings") }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("New folder") },
                                leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    showNewFolderDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Upload file") },
                                leadingIcon = { Icon(Icons.Filled.UploadFile, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    uploadLauncher.launch(arrayOf("*/*"))
                                },
                            )
                            if (isAdmin) {
                                // Quick deep link to the admin backup screen
                                // (the server enforces admin rights anyway).
                                DropdownMenuItem(
                                    text = { Text("Backup") },
                                    leadingIcon = { Icon(Icons.Filled.Backup, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        navController.navigate("admin/backup")
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            BreadcrumbRow(
                crumbs = state.crumbs,
                onCrumbClick = viewModel::navigateToCrumb,
            )
            HorizontalDivider()

            state.uploadProgress?.let { progress ->
                TransferProgressRow("Uploading ${progress.name}", progress.sentBytes, progress.totalBytes)
                HorizontalDivider()
            }

            state.downloadProgress?.let { progress ->
                TransferProgressRow(
                    downloadLabel(progress),
                    progress.sentBytes,
                    progress.totalBytes,
                )
                HorizontalDivider()
            }

            if (state.loading && state.items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (state.items.isEmpty() && state.error != null) {
                // The folder listing failed (and nothing stale is left to show)
                // — surface the error instead of pretending the folder is empty.
                Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        state.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else if (state.items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "This folder is empty",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.items, key = { it.id }) { item ->
                        FileRow(
                            item = item,
                            selectionMode = state.selectionMode,
                            selected = item.id in state.selection,
                            onClick = {
                                when {
                                    state.selectionMode -> viewModel.toggleSelection(item)
                                    item.isFolder -> viewModel.openFolder(item)
                                    else -> viewModel.open(item)
                                }
                            },
                            onLongClick = {
                                if (!item.isFolder) viewModel.toggleSelection(item)
                            },
                            onDownload = { downloadAction(listOf(item)) },
                            onRename = { renameTarget = item },
                            onDelete = { deleteTarget = item },
                        )
                    }
                }
            }
        }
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
                        viewModel.createFolder(folderName)
                        showNewFolderDialog = false
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.rename(target, newName)
                        renameTarget = null
                    },
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${if (target.isFolder) "folder" else "file"}?") },
            text = {
                Text(
                    if (target.isFolder) {
                        "\"${target.name}\" and everything inside it will be deleted permanently."
                    } else {
                        "\"${target.name}\" will be deleted permanently."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(target)
                        deleteTarget = null
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun BreadcrumbRow(
    crumbs: List<Crumb>,
    onCrumbClick: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Text(" / ", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val isCurrent = index == crumbs.lastIndex
            Text(
                text = crumb.name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                maxLines = 1,
                modifier = Modifier
                    .clickable(enabled = !isCurrent) { onCrumbClick(index) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun FileRow(
    item: FileItemDto,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onClick() },
                enabled = !item.isFolder,
            )
        } else {
            Icon(
                imageVector = iconFor(item),
                contentDescription = null,
                tint = if (item.isFolder) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (item.isFolder) {
                    FileFormat.formatDate(item.updatedAt)
                } else {
                    "${FileFormat.formatSize(item.size)} · ${FileFormat.formatDate(item.updatedAt)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!selectionMode) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${item.name}")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (!item.isFolder) {
                        DropdownMenuItem(
                            text = { Text("Download") },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDownload()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

/** Shared by the file browser and search result rows. */
internal fun iconFor(item: FileItemDto): androidx.compose.ui.graphics.vector.ImageVector {
    if (item.isFolder) return Icons.Filled.Folder
    // effectiveMime falls back to the file extension when the stored type is
    // missing or a generic octet-stream (e.g. files shared in before the
    // share-upload MIME fix), so icons stay correct for those too.
    val mime = effectiveMime(item.mimeType, item.name)
    return when {
        mime.startsWith("image/") -> Icons.Filled.Image
        mime.startsWith("video/") -> Icons.Filled.PlayArrow
        mime.startsWith("audio/") -> Icons.Filled.MusicNote
        mime == "application/pdf" -> Icons.Filled.PictureAsPdf
        mime.startsWith("text/") -> Icons.Filled.Description
        else -> Icons.Filled.InsertDriveFile
    }
}