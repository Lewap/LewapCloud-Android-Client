package com.lewapcloud.client.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.ui.common.StoragePhotosSwitcher

/** Loads the next page when the user is within this many cells of the end. */
private const val LOAD_MORE_THRESHOLD = 10

/**
 * Builds the absolute thumbnail URL for [fileId]. The request flows through
 * the app's authenticated OkHttp client (via Coil), so the Bearer token and
 * the configured server URL are applied automatically (AGENTS.md §6–§7).
 */
internal fun thumbnailUrl(serverUrl: String, fileId: Long): String =
    "$serverUrl/api/files/$fileId/thumbnail?size=256"

/**
 * Proton-Drive-style photo grid (Phase 1). Shows the caller's own image files,
 * newest first, in a 3-column grid with server-generated thumbnails and
 * infinite scroll. Tapping a photo opens the fullscreen viewer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoGalleryRoute(
    navController: NavHostController,
    viewModel: PhotoGalleryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()

    val gridState = rememberLazyGridState()

    // Trigger the next page load as the user nears the end of the list. The
    // repository guards against re-entrancy / exhausted lists internally.
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            state.photos.isNotEmpty() && lastVisible >= state.photos.size - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadNextPage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                // No title: the Storage|Photos switcher identifies the mode. It
                // lives in the navigationIcon slot so it stays anchored on the
                // left — the same position it has on the Storage screen.
                title = {},
                navigationIcon = {
                    StoragePhotosSwitcher(
                        photosSelected = true,
                        onStorageClick = {
                            // Prefer popping back to the Storage screen; fall
                            // back to a fresh navigation if the back stack was
                            // lost (e.g. process-death restore).
                            if (!navController.popBackStack()) {
                                navController.navigate("files")
                            }
                        },
                        onPhotosClick = { /* already here */ },
                    )
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.photos.isEmpty() && state.loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                state.photos.isEmpty() && state.error != null -> {
                    EmptyState(
                        message = state.error.orEmpty(),
                        action = { TextButton(onClick = viewModel::refresh) { Text("Retry") } },
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                state.photos.isEmpty() && state.loadedOnce -> {
                    EmptyState(
                        message = "No photos yet.\nUpload images from the Storage tab.",
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.photos, key = { it.id }) { photo ->
                            PhotoThumbnail(
                                photo = photo,
                                serverUrl = serverUrl,
                                onClick = { navController.navigate("photos/viewer/${photo.id}") },
                            )
                        }
                    }
                    // Bottom spinner while appending the next page.
                    if (state.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                                .size(32.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoThumbnail(
    photo: FileItemDto,
    serverUrl: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = thumbnailUrl(serverUrl, photo.id),
            contentDescription = photo.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Image,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}
