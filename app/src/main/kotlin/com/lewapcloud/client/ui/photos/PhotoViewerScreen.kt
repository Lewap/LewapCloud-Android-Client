package com.lewapcloud.client.ui.photos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.SubcomposeAsyncImage
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.data.repository.AlbumMembership
import com.lewapcloud.client.ui.common.TransferProgressRow
import com.lewapcloud.client.ui.common.downloadLabel
import com.lewapcloud.client.ui.common.rememberDownloadAction
import com.lewapcloud.client.util.FileFormat
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable

/**
 * Builds the absolute full-resolution preview URL for [fileId]. The server
 * serves images inline from `GET /api/files/{id}/preview` (AGENTS.md §5.2);
 * the request flows through the app's authenticated OkHttp client (via Coil),
 * so the Bearer token and the configured server URL are applied automatically.
 */
internal fun previewUrl(serverUrl: String, fileId: Long): String =
    "$serverUrl/api/files/$fileId/preview"

/**
 * Fullscreen photo viewer (Phase 1 of the Photos tab). A horizontal pager over
 * the shared [com.lewapcloud.client.data.repository.PhotoGalleryRepository]
 * list, with pinch-zoom / double-tap-zoom / pan per photo, tap-to-toggle
 * chrome, and open / download / delete actions.
 *
 * @param fileId the photo to open first (from the nav route); the pager starts
 *   at this photo's index, or page 0 for a deep link / process-death restore.
 */
@Composable
fun PhotoViewerRoute(
    navController: NavHostController,
    fileId: Long?,
    viewModel: PhotoViewerViewModel = hiltViewModel(),
) {
    val galleryState by viewModel.galleryState.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val openingFile by viewModel.openingFile.collectAsStateWithLifecycle()

    val photos = galleryState.photos
    val snackbarHostState = remember { SnackbarHostState() }

    // Viewer chrome (toolbar + info bar) visibility; toggled by tapping a photo.
    var uiVisible by remember { mutableStateOf(true) }
    var deleteTarget by remember { mutableStateOf<FileItemDto?>(null) }

    // Album sheet (add/remove the on-screen photo's album memberships).
    var showAlbumSheet by remember { mutableStateOf(false) }

    // Handles the WRITE_EXTERNAL_STORAGE request on API 26–28 before saving.
    val downloadAction = rememberDownloadAction(
        onDownload = viewModel::download,
        onPermissionDenied = {
            viewModel.showMessage("Storage permission is required to save downloads")
        },
    )

    // Auto-pop when the list is empty after a completed load: the last photo
    // was deleted here, or a deep link found no photos at all.
    LaunchedEffect(photos.isEmpty(), galleryState.loadedOnce, galleryState.loading) {
        if (photos.isEmpty() && galleryState.loadedOnce && !galleryState.loading) {
            navController.popBackStack()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val pagerState = rememberPagerState(
        initialPage = remember(fileId) {
            viewModel.indexOf(fileId ?: -1L).coerceAtLeast(0)
        },
        pageCount = { photos.size },
    )

    // Deep link / process-death restore: the list may not have loaded yet when
    // this route was composed. Jump to the requested photo once it arrives
    // (only once — later page appends must not yank the user back).
    var jumpedToTarget by remember { mutableStateOf(false) }
    LaunchedEffect(photos.isNotEmpty()) {
        if (photos.isNotEmpty() && !jumpedToTarget) {
            jumpedToTarget = true
            val target = viewModel.indexOf(fileId ?: -1L)
            if (target > 0 && pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    val currentPage = pagerState.currentPage
    val currentPhoto = photos.getOrNull(currentPage)

    // The album sheet belongs to one photo: close it when the pager moves on,
    // and (re)load the membership rows whenever it opens.
    LaunchedEffect(currentPage) { showAlbumSheet = false }
    LaunchedEffect(showAlbumSheet, currentPhoto?.id) {
        if (showAlbumSheet && currentPhoto != null) viewModel.loadMemberships(currentPhoto.id)
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (photos.isEmpty()) {
                // Initial load (deep link) — the VM fetches page 0 in its init.
                when {
                    galleryState.loading -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color.White,
                    )
                    galleryState.error != null -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = galleryState.error.orEmpty(),
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = viewModel::refresh) {
                            Text("Retry", color = Color.White)
                        }
                    }
                    else -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color.White,
                    )
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    ZoomablePhoto(
                        photo = photos[page],
                        serverUrl = serverUrl,
                        onTap = { uiVisible = !uiVisible },
                    )
                }

                AnimatedVisibility(visible = uiVisible) {
                    currentPhoto?.let { photo ->
                        Column(modifier = Modifier.fillMaxSize()) {
                            ViewerTopBar(
                                pageIndex = currentPage + 1,
                                pageCount = photos.size,
                                onBack = { navController.popBackStack() },
                                onAddToAlbum = { showAlbumSheet = true },
                                onOpen = { viewModel.open(photo) },
                                onDownload = { downloadAction(listOf(photo)) },
                                onDelete = { deleteTarget = photo },
                                opening = openingFile,
                            )
                            Box(modifier = Modifier.weight(1f))
                            ViewerInfoBar(photo = photo)
                        }
                    }
                }

                // Download progress floats above the chrome while a save runs.
                downloadProgress?.let { progress ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 3.dp,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        TransferProgressRow(
                            downloadLabel(progress),
                            progress.sentBytes,
                            progress.totalBytes,
                        )
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete photo?") },
            text = { Text("\"${target.name}\" will be deleted from the server.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    viewModel.delete(target)
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    currentPhoto?.let { photo ->
        if (showAlbumSheet) {
            AlbumMembershipSheet(
                fileId = photo.id,
                viewModel = viewModel,
                onDismiss = { showAlbumSheet = false },
            )
        }
    }
}

/**
 * Bottom sheet listing every album with the photo's membership (checkmark).
 * Tapping a row adds/removes the photo; "New album…" creates an album and
 * adds the photo in one step (AGENTS.md §5.7).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumMembershipSheet(
    fileId: Long,
    viewModel: PhotoViewerViewModel,
    onDismiss: () -> Unit,
) {
    val memberships by viewModel.memberships.collectAsStateWithLifecycle()
    val loading by viewModel.membershipsLoading.collectAsStateWithLifecycle()
    var showNewAlbumDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = "Albums",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            when {
                loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
                memberships.isEmpty() -> Text(
                    text = "No albums yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                else -> memberships.forEach { membership ->
                    AlbumMembershipRow(
                        membership = membership,
                        onClick = {
                            viewModel.toggleMembership(
                                membership.album.id,
                                fileId,
                                membership.isMember,
                            )
                        },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showNewAlbumDialog = true }
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.LibraryAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "New album…",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }

    if (showNewAlbumDialog) {
        AlbumNameDialog(
            title = "New album",
            confirmLabel = "Create",
            onDismiss = { showNewAlbumDialog = false },
            onConfirm = { viewModel.createAlbumWithPhoto(it, fileId) },
        )
    }
}

/** One album row in the membership sheet: name + count, checkmark when a member. */
@Composable
private fun AlbumMembershipRow(
    membership: AlbumMembership,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = membership.album.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = with(membership.album.photoCount) {
                    if (this == 1) "1 photo" else "$this photos"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (membership.isMember) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "In album",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** One pager page: the full-resolution photo with pinch/double-tap zoom. */
@Composable
private fun ZoomablePhoto(
    photo: FileItemDto,
    serverUrl: String,
    onTap: () -> Unit,
) {
    // Size.Zero = use the layout size as the content size, so pan bounds match
    // the visible page. Each page gets its own zoom state; leaving a page
    // disposes it (the image resets to 1x when swiped back to).
    val zoomState = rememberZoomState(maxScale = 5f, contentSize = Size.Zero)
    SubcomposeAsyncImage(
        model = previewUrl(serverUrl, photo.id),
        contentDescription = photo.name,
        modifier = Modifier
            .fillMaxSize()
            // onTap toggles the viewer chrome; a transparent overlay would
            // break pinch-zoom, so the gesture rides on the image itself.
            .zoomable(zoomState, onTap = { onTap() }),
        contentScale = ContentScale.Fit,
        loading = {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    color = Color.White,
                )
            }
        },
        error = {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.BrokenImage,
                    contentDescription = null,
                    tint = Color.White,
                )
                Text(
                    text = "Could not load photo",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
    )
}

/** Translucent top toolbar: back, page indicator, albums / open / download / delete. */
@Composable
private fun ViewerTopBar(
    pageIndex: Int,
    pageCount: Int,
    onBack: () -> Unit,
    onAddToAlbum: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    opening: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
            )
        }
        Text(
            text = "$pageIndex / $pageCount",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Box(modifier = Modifier.weight(1f))
        IconButton(onClick = onAddToAlbum) {
            Icon(
                imageVector = Icons.Filled.LibraryAdd,
                contentDescription = "Albums",
                tint = Color.White,
            )
        }
        IconButton(onClick = onOpen, enabled = !opening) {
            if (opening) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open with another app",
                    tint = Color.White,
                )
            }
        }
        IconButton(onClick = onDownload) {
            Icon(
                imageVector = Icons.Filled.Download,
                contentDescription = "Save to Downloads",
                tint = Color.White,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Delete",
                tint = Color.White,
            )
        }
    }
}

/** Translucent bottom bar with the photo name and size · date. */
@Composable
private fun ViewerInfoBar(photo: FileItemDto) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = photo.name,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${FileFormat.formatSize(photo.size)} · ${FileFormat.formatDate(photo.updatedAt)}",
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}