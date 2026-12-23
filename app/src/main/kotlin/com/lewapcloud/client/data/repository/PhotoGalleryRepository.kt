package com.lewapcloud.client.data.repository

import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.FileItemDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * UI state for the photo grid / viewer. The repository is a Hilt singleton so
 * the loaded list and pagination position survive navigation between the grid
 * and the fullscreen viewer (and back), avoiding a refetch on every switch.
 */
data class PhotoGalleryState(
    val photos: List<FileItemDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** True once the server returned a short page — no more photos to load. */
    val exhausted: Boolean = false,
    /** True once at least one full load completed (even if it returned zero photos). */
    val loadedOnce: Boolean = false,
)

/**
 * Owns the photo list + pagination for the Photos tab. The server endpoint
 * (`GET /api/files/photos`) returns a bare `[FileItem]` array paginated with
 * `page`/`size`; the end of the list is signalled by a short page
 * (`data.size < size`) — there is no total count (AGENTS.md §5.2).
 *
 * Items are deduplicated by id when appending a page, so a photo that moved
 * between pages (e.g. a new upload shifting `createdAt DESC` order) is not
 * shown twice.
 */
@Singleton
class PhotoGalleryRepository @Inject constructor(
    private val api: ApiService,
) {

    private val _state = MutableStateFlow(PhotoGalleryState())
    val state: StateFlow<PhotoGalleryState> = _state.asStateFlow()

    /** Serialises refresh/append so concurrent triggers can't double-fetch. */
    private val mutex = Mutex()

    /** Next page to fetch; reset to 1 by [refresh]. */
    private var nextPage = 1

    /** Reloads page 0 from the server (fresh entry / pull-to-refresh). */
    suspend fun refresh() = mutex.withLock {
        _state.update { it.copy(loading = true, error = null) }
        val result = apiCall { api.getPhotos(page = 0, size = PAGE_SIZE) }
        _state.update { s ->
            when (result) {
                is ApiResult.Success -> {
                    nextPage = 1
                    s.copy(
                        photos = result.data,
                        loading = false,
                        exhausted = result.data.size < PAGE_SIZE,
                        loadedOnce = true,
                    )
                }
                is ApiResult.Error -> s.copy(loading = false, error = result.message)
            }
        }
    }

    /**
     * Appends the next page. No-op while a load is in flight or the list is
     * exhausted. Called by the grid as the user scrolls near the end.
     */
    suspend fun loadNextPage() = mutex.withLock {
        val current = _state.value
        if (current.loading || current.exhausted) return@withLock
        _state.update { it.copy(loading = true) }
        val page = nextPage
        val result = apiCall { api.getPhotos(page = page, size = PAGE_SIZE) }
        _state.update { s ->
            when (result) {
                is ApiResult.Success -> {
                    val existingIds = s.photos.mapTo(HashSet()) { it.id }
                    val fresh = result.data.filter { it.id !in existingIds }
                    nextPage = page + 1
                    s.copy(
                        photos = s.photos + fresh,
                        loading = false,
                        exhausted = result.data.size < PAGE_SIZE,
                        loadedOnce = true,
                    )
                }
                is ApiResult.Error -> s.copy(loading = false, error = result.message)
            }
        }
    }

    /** Index of the photo with [fileId] in the current list, or -1. */
    fun indexOf(fileId: Long): Int = _state.value.photos.indexOfFirst { it.id == fileId }

    /** Removes a photo from the list (after a delete from the viewer). */
    fun remove(fileId: Long) {
        _state.update { s -> s.copy(photos = s.photos.filterNot { it.id == fileId }) }
    }

    companion object {
        /** Matches the server default page size (AGENTS.md §5.2). */
        const val PAGE_SIZE = 50
    }
}
