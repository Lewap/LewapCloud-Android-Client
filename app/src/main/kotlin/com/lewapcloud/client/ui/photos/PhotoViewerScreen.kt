package com.lewapcloud.client.ui.photos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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

/** Translucent top toolbar: back, page indicator, open / download / delete. */
@Composable
private fun ViewerTopBar(
    pageIndex: Int,
    pageCount: Int,
    onBack: () -> Unit,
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