package com.lewapcloud.client.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.repository.PhotoGalleryRepository
import com.lewapcloud.client.data.repository.PhotoGalleryState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Thin ViewModel over the singleton [PhotoGalleryRepository]. The repository
 * keeps the photo list alive across grid/viewer navigation, so this only
 * triggers the initial load (if the list was never fetched) and forwards
 * scroll-driven page loads.
 */
@HiltViewModel
class PhotoGalleryViewModel @Inject constructor(
    private val repository: PhotoGalleryRepository,
    sessionManager: SessionManager,
) : ViewModel() {

    val state: StateFlow<PhotoGalleryState> = repository.state

    /** Configured server URL, used to build absolute thumbnail/preview URLs. */
    val serverUrl: StateFlow<String> = sessionManager.serverUrl

    init {
        viewModelScope.launch {
            // Only fetch when the list was never loaded; a returning user
            // keeps their scroll position and data (the viewer's deletes are
            // reflected through the shared repository). The `loading` guard
            // avoids a second fetch when another screen already triggered one.
            val current = repository.state.value
            if (!current.loadedOnce && !current.loading) repository.refresh()
        }
    }

    fun loadNextPage() {
        viewModelScope.launch { repository.loadNextPage() }
    }

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }
}
