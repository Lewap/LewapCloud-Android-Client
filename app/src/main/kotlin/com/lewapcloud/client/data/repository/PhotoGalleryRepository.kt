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
 * Which photo list the repository currently serves: the flat gallery
 * (`GET /api/files/photos`) or one album (`GET /api/albums/{id}/photos`).
 * Both endpoints share the page/size + short-page contract (AGENTS.md §5.2/§5.7).
 */
sealed interface PhotoScope {
    data object All : PhotoScope
    data class Album(val albumId: Long) : PhotoScope
}

/**
 * UI state for the photo grid / viewer. The repository is a Hilt singleton so
 * the loaded list and pagination position survive navigation between the grid
 * and the fullscreen viewer (and back), avoiding a refetch on every switch.
 */
data class PhotoGalleryState(
    val scope: PhotoScope = PhotoScope.All,
    val photos: List<FileItemDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** True once the server returned a short page — no more photos to load. */
    val exhausted: Boolean = false,
    /** True once at least one full load completed (even if it returned zero photos). */
    val loadedOnce: Boolean = false,
)

/**
 * Owns the photo list + pagination for the Photos tab, the album detail
 * screen and the fullscreen viewer. The server endpoints (`GET
 * /api/files/photos`, `GET /api/albums/{id}/photos`) return a bare
 * `[FileItem]` array paginated with `page`/`size`; the end of the list is
 * signalled by a short page (`data.size < size`) — there is no total count
 * (AGENTS.md §5.2/§5.7).
 *
 * The current [PhotoScope] decides which endpoint is served; [enterScope]
 * switches between the flat gallery and an album. Items are deduplicated by
 * id when appending a page, so a photo that moved between pages (e.g. a new
 * upload shifting `createdAt DESC` order) is not shown twice.
 */
@Singleton
class PhotoGalleryRepository @Inject constructor(
    private val api: ApiService,
) {

    private val _state = MutableStateFlow(PhotoGalleryState())
    val state: StateFlow<PhotoGalleryState> = _state.asStateFlow()

    /** Serialises refresh/append so concurrent triggers can't double-fetch. */
    private val mutex = Mutex()

    /** Next page to fetch; reset to 1 by a page-0 load. */
    private var nextPage = 1

    /**
     * Points the repository at [scope] and loads its first page. No-op when
     * the repository is already in [scope] (loaded or loading) — returning
     * from the viewer must not refetch. A different scope resets the list.
     */
    suspend fun enterScope(scope: PhotoScope) = mutex.withLock {
        val current = _state.value
        if (current.scope == scope && (current.loadedOnce || current.loading)) return@withLock
        _state.value = PhotoGalleryState(scope = scope, loading = true)
        loadPage(0)
    }

    /** Reloads page 0 of the current scope from the server (retry / pull-to-refresh). */
    suspend fun refresh() = mutex.withLock {
        _state.update { it.copy(loading = true, error = null) }
        loadPage(0)
    }

    /**
     * Appends the next page. No-op while a load is in flight or the list is
     * exhausted. Called by the grid as the user scrolls near the end.
     */
    suspend fun loadNextPage() = mutex.withLock {
        val current = _state.value
        if (current.loading || current.exhausted) return@withLock
        _state.update { it.copy(loading = true) }
        loadPage(nextPage)
    }

    /** Fetches [page] for the current scope; page 0 replaces the list. */
    private suspend fun loadPage(page: Int) {
        val result = when (val scope = _state.value.scope) {
            PhotoScope.All -> apiCall { api.getPhotos(page = page, size = PAGE_SIZE) }
            is PhotoScope.Album ->
                apiCall { api.getAlbumPhotos(scope.albumId, page = page, size = PAGE_SIZE) }
        }
        _state.update { s ->
            when (result) {
                is ApiResult.Success -> {
                    nextPage = if (page == 0) 1 else page + 1
                    val photos = if (page == 0) result.data else {
                        val existingIds = s.photos.mapTo(HashSet()) { it.id }
                        s.photos + result.data.filter { it.id !in existingIds }
                    }
                    s.copy(
                        photos = photos,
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

    /**
     * Removes a photo from the list — after a delete from the viewer, or
     * after dropping its membership while paging through that album.
     */
    fun remove(fileId: Long) {
        _state.update { s -> s.copy(photos = s.photos.filterNot { it.id == fileId }) }
    }

    companion object {
        /** Matches the server default page size (AGENTS.md §5.2). */
        const val PAGE_SIZE = 50
    }
}
