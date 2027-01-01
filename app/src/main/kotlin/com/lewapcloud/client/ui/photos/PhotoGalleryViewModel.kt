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
 * Thin ViewModel over the singleton [PhotoGalleryRepository] (photo list) and
 * [AlbumRepository] (the album strip). The repository keeps the list alive
 * across grid/viewer/album navigation, so this only forwards scope entry,
 * scroll-driven page loads and album-strip refreshes.
 */
@HiltViewModel
class PhotoGalleryViewModel @Inject constructor(
    private val repository: PhotoGalleryRepository,
    private val albumRepository: AlbumRepository,
    sessionManager: SessionManager,
) : ViewModel() {

    val state: StateFlow<PhotoGalleryState> = repository.state

    /** Configured server URL, used to build absolute thumbnail/preview URLs. */
    val serverUrl: StateFlow<String> = sessionManager.serverUrl

    /** Album strip data (AGENTS.md §5.7). */
    val albums: StateFlow<List<AlbumResponseDto>> = albumRepository.albums

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * Points the gallery at the flat photo list. The route calls this on
     * every (re-)entry: after an album visit the repository sits in album
     * scope, so the flat list has to be re-entered (and refetched).
     */
    fun enterGallery() {
        viewModelScope.launch { repository.enterScope(PhotoScope.All) }
    }

    /**
     * Refreshes the album strip. Called on tab (re-)entry so covers/counts
     * reflect albums edited from the viewer or the album detail screen.
     */
    fun refreshAlbums() {
        viewModelScope.launch { albumRepository.refresh() }
    }

    fun loadNextPage() {
        viewModelScope.launch { repository.loadNextPage() }
    }

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    /** Creates an album (name pre-validated by the dialog; 409s surface here). */
    fun createAlbum(name: String) {
        viewModelScope.launch {
            when (val result = albumRepository.create(name)) {
                is ApiResult.Success -> _message.value = "Created album \"${result.data.name}\""
                is ApiResult.Error -> _message.value = result.message
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}