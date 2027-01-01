package com.lewapcloud.client.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import com.lewapcloud.client.data.remote.dto.AlbumResponseDto
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.ui.common.StoragePhotosSwitcher

/** Loads the next page when the user is within this many cells of the end. */
internal const val LOAD_MORE_THRESHOLD = 10

/**
 * Builds the absolute thumbnail URL for [fileId]. The request flows through
 * the app's authenticated OkHttp client (via Coil), so the Bearer token and
 * the configured server URL are applied automatically (AGENTS.md §6–§7).
 */
internal fun thumbnailUrl(serverUrl: String, fileId: Long): String =
    "$serverUrl/api/files/$fileId/thumbnail?size=256"

/**
 * Proton-Drive-style photo screen: an album strip (AGENTS.md §5.7) above the
 * caller's image files — newest first, in a 3-column grid with
 * server-generated thumbnails and infinite scroll. Tapping an album opens its
 * detail screen; tapping a photo opens the fullscreen viewer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoGalleryRoute(
    navController: NavHostController,
    viewModel: PhotoGalleryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val gridState = rememberLazyGridState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showNewAlbumDialog by remember { mutableStateOf(false) }

    // (Re-)enter the flat gallery scope and refresh the album strip whenever
    // this tab (re-)enters composition — e.g. after popping back from an
    // album, where the repository sits in album scope and covers/counts may
    // have changed. enterScope is a no-op when already in the flat scope.
    LaunchedEffect(Unit) {
        viewModel.enterGallery()
        viewModel.refreshAlbums()
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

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
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            AlbumStrip(
                albums = albums,
                serverUrl = serverUrl,
                onAlbumClick = { album ->
                    navController.navigate("photos/album/${album.id}")
                },
                onNewAlbumClick = { showNewAlbumDialog = true },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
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

    if (showNewAlbumDialog) {
        AlbumNameDialog(
            title = "New album",
            confirmLabel = "Create",
            onDismiss = { showNewAlbumDialog = false },
            onConfirm = viewModel::createAlbum,
        )
    }
}

/**
 * Horizontal strip of the caller's albums (cover thumbnail + name + photo
 * count), with a trailing "New album" affordance. Empty albums show a
 * placeholder icon instead of a cover.
 */
@Composable
private fun AlbumStrip(
    albums: List<AlbumResponseDto>,
    serverUrl: String,
    onAlbumClick: (AlbumResponseDto) -> Unit,
    onNewAlbumClick: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(albums, key = { it.id }) { album ->
            AlbumCard(
                album = album,
                serverUrl = serverUrl,
                onClick = { onAlbumClick(album) },
            )
        }
        item {
            Column(
                modifier = Modifier
                    .width(ALBUM_CARD_WIDTH)
                    .clickable(onClick = onNewAlbumClick),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(ALBUM_COVER_SIZE)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "New album",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AlbumCard(
    album: AlbumResponseDto,
    serverUrl: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(ALBUM_CARD_WIDTH)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(ALBUM_COVER_SIZE)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val coverFileId = album.coverFileId
            if (coverFileId != null) {
                AsyncImage(
                    model = thumbnailUrl(serverUrl, coverFileId),
                    contentDescription = album.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = album.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = "${album.photoCount}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ALBUM_CARD_WIDTH = 96.dp
private val ALBUM_COVER_SIZE = 96.dp

@Composable
internal fun PhotoThumbnail(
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
internal fun EmptyState(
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
