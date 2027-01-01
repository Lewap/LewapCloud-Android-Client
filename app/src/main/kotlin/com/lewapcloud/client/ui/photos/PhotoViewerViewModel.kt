package com.lewapcloud.client.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.data.repository.AlbumMembership
import com.lewapcloud.client.data.repository.AlbumRepository
import com.lewapcloud.client.data.repository.PhotoGalleryRepository
import com.lewapcloud.client.data.repository.PhotoGalleryState
import com.lewapcloud.client.data.repository.PhotoScope
import com.lewapcloud.client.util.DownloadProgress
import com.lewapcloud.client.util.FileDownloader
import com.lewapcloud.client.util.FileOpener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the fullscreen photo viewer. The photo list comes from the shared
 * [PhotoGalleryRepository] (so deletes made here are reflected in the grid),
 * while viewer-specific state (snackbar message, download/open progress,
 * album-sheet state) lives here. The repository state is exposed directly —
 * not re-combined — so the list is available on the very first composition
 * (no empty-state flash).
 */
@HiltViewModel
class PhotoViewerViewModel @Inject constructor(
    private val repository: PhotoGalleryRepository,
    private val albumRepository: AlbumRepository,
    sessionManager: SessionManager,
    private val api: ApiService,
    private val fileOpener: FileOpener,
    private val fileDownloader: FileDownloader,
) : ViewModel() {

    val galleryState: StateFlow<PhotoGalleryState> = repository.state

    /** Configured server URL, used to build the full-resolution preview URL. */
    val serverUrl: StateFlow<String> = sessionManager.serverUrl

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _downloadProgress = MutableStateFlow<DownloadProgress?>(null)
    val downloadProgress: StateFlow<DownloadProgress?> = _downloadProgress.asStateFlow()

    private val _openingFile = MutableStateFlow(false)
    val openingFile: StateFlow<Boolean> = _openingFile.asStateFlow()

    /** Album membership rows for the photo currently open in the sheet. */
    private val _memberships = MutableStateFlow<List<AlbumMembership>>(emptyList())
    val memberships: StateFlow<List<AlbumMembership>> = _memberships.asStateFlow()

    private val _membershipsLoading = MutableStateFlow(false)
    val membershipsLoading: StateFlow<Boolean> = _membershipsLoading.asStateFlow()

    init {
        viewModelScope.launch {
            // Deep-link / process-death restore: the grid may not have loaded
            // the list yet. Fetch page 0 if it was never loaded (and no other
            // screen's load is already in flight).
            val current = repository.state.value
            if (!current.loadedOnce && !current.loading) repository.refresh()
        }
    }

    /** Retries the page-0 load (used by the viewer's empty/error state). */
    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    /** Index of [fileId] in the shared list, or -1. */
    fun indexOf(fileId: Long): Int = repository.indexOf(fileId)

    /** Hands the current photo to the OS via FileProvider + ACTION_VIEW. */
    fun open(file: FileItemDto) {
        if (_openingFile.value) return
        viewModelScope.launch {
            _openingFile.value = true
            val result = fileOpener.downloadAndOpen(file.id, file.name, file.mimeType)
            _openingFile.value = false
            if (result is ApiResult.Error) _message.value = result.message
        }
    }

    /**
     * Saves [items] to the device's Downloads folder (single foreground
     * download at a time). Mirrors FileBrowserViewModel.downloadAll but for
     * the viewer's single-file case.
     */
    fun download(items: List<FileItemDto>) {
        val files = items.filter { !it.isFolder }
        if (files.isEmpty()) return
        if (_downloadProgress.value != null) return
        viewModelScope.launch {
            var lastError: String? = null
            files.forEachIndexed { index, item ->
                _downloadProgress.value =
                    DownloadProgress(item.name, 0L, item.size, index + 1, files.size)
                val result = fileDownloader.download(item) { sent, total ->
                    _downloadProgress.value =
                        _downloadProgress.value?.copy(sentBytes = sent, totalBytes = total)
                }
                if (result is ApiResult.Error) lastError = result.message
            }
            _downloadProgress.value = null
            _message.value = lastError
                ?: "Saved \"${files.first().name}\" to Downloads"
        }
    }

    /** Deletes [file] on the server, then removes it from the shared list. */
    fun delete(file: FileItemDto) {
        viewModelScope.launch {
            val result = apiCall { api.deleteFile(file.id) }
            when (result) {
                is ApiResult.Success -> {
                    repository.remove(file.id)
                    _message.value = "Deleted \"${file.name}\""
                }
                is ApiResult.Error -> _message.value = result.message
            }
        }
    }

    // --- Album membership (the viewer's album sheet) ---

    /**
     * Loads the membership of [fileId] in every album (probing each album's
     * first page — the server has no "albums of a file" endpoint). Called
     * when the sheet opens; the album list is ensured first for deep links.
     */
    fun loadMemberships(fileId: Long) {
        viewModelScope.launch {
            _membershipsLoading.value = true
            albumRepository.ensureLoaded()
            _memberships.value = albumRepository.membershipsFor(fileId)
            _membershipsLoading.value = false
        }
    }

    /**
     * Adds/removes [fileId] from [albumId]. When the photo is dropped from
     * the album the gallery is currently scoped to, it also leaves the shared
     * list — the viewer then auto-pops if it was the last one (same behavior
     * as a delete).
     */
    fun toggleMembership(albumId: Long, fileId: Long, currentlyMember: Boolean) {
        viewModelScope.launch {
            val result = if (currentlyMember) {
                albumRepository.removePhoto(albumId, fileId)
            } else {
                albumRepository.addPhoto(albumId, fileId)
            }
            when (result) {
                is ApiResult.Success -> {
                    // Flip the checkmark and adjust the row's count locally so
                    // the open sheet stays in sync without re-probing albums.
                    val delta = if (currentlyMember) -1 else 1
                    _memberships.value = _memberships.value.map {
                        if (it.album.id == albumId) {
                            it.copy(
                                isMember = !currentlyMember,
                                album = it.album.copy(
                                    photoCount = (it.album.photoCount + delta).coerceAtLeast(0),
                                ),
                            )
                        } else {
                            it
                        }
                    }
                    if (currentlyMember &&
                        repository.state.value.scope == PhotoScope.Album(albumId)
                    ) {
                        repository.remove(fileId)
                    }
                }
                is ApiResult.Error -> _message.value = result.message
            }
        }
    }

    /**
     * Creates an album and immediately adds [fileId] to it (the sheet's
     * "New album…" flow), then refreshes the membership rows.
     */
    fun createAlbumWithPhoto(name: String, fileId: Long) {
        viewModelScope.launch {
            when (val created = albumRepository.create(name)) {
                is ApiResult.Success -> {
                    val added = albumRepository.addPhoto(created.data.id, fileId)
                    if (added is ApiResult.Error) {
                        _message.value = added.message
                    } else {
                        _message.value = "Added to \"${created.data.name}\""
                        loadMemberships(fileId)
                    }
                }
                is ApiResult.Error -> _message.value = created.message
            }
        }
    }

    fun showMessage(message: String) {
        _message.value = message
    }

    fun consumeMessage() {
        _message.value = null
    }
}
