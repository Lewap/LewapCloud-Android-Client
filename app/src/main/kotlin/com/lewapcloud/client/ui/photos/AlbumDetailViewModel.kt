package com.lewapcloud.client.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.repository.AlbumRepository
import com.lewapcloud.client.data.repository.PhotoGalleryRepository
import com.lewapcloud.client.data.repository.PhotoGalleryState
import com.lewapcloud.client.data.repository.PhotoScope
import com.lewapcloud.client.data.remote.dto.AlbumResponseDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the album detail screen. The photo list comes from the shared
 * [PhotoGalleryRepository], pointed at this album's scope — the same list the
 * fullscreen viewer pages through, so deletes/adds here and there stay in sync.
 */
@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    private val repository: PhotoGalleryRepository,
    private val albumRepository: AlbumRepository,
    sessionManager: SessionManager,
) : ViewModel() {

    val state: StateFlow<PhotoGalleryState> = repository.state

    /** Configured server URL, used to build absolute thumbnail URLs. */
    val serverUrl: StateFlow<String> = sessionManager.serverUrl

    /** Cached album list (for the title); refreshed on entry. */
    val albums: StateFlow<List<AlbumResponseDto>> = albumRepository.albums

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var albumId: Long = -1L

    /**
     * Points the gallery repository at this album and refreshes the album
     * list (covers/counts may have changed while we were away). Called from
     * the route's LaunchedEffect on every (re-)entry; [enterScope] is a
     * no-op when the repository already sits in this scope.
     */
    fun enterAlbum(id: Long) {
        albumId = id
        viewModelScope.launch {
            repository.enterScope(PhotoScope.Album(id))
            albumRepository.refresh()
        }
    }

    fun loadNextPage() {
        viewModelScope.launch { repository.loadNextPage() }
    }

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    /** Renames the album (name pre-validated by the dialog; 409s surface here). */
    fun rename(name: String) {
        viewModelScope.launch {
            when (val result = albumRepository.rename(albumId, name)) {
                is ApiResult.Success -> _message.value = "Renamed to \"${result.data.name}\""
                is ApiResult.Error -> _message.value = result.message
            }
        }
    }

    /**
     * Deletes the album (its photos survive). [onDeleted] pops the screen on
     * success; errors surface as a snackbar message.
     */
    fun deleteAlbum(onDeleted: () -> Unit) {
        viewModelScope.launch {
            when (val result = albumRepository.delete(albumId)) {
                is ApiResult.Success -> onDeleted()
                is ApiResult.Error -> _message.value = result.message
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}