package com.lewapcloud.client.data.repository

import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.AddAlbumPhotoRequest
import com.lewapcloud.client.data.remote.dto.AlbumDto
import com.lewapcloud.client.data.remote.dto.AlbumRequest
import com.lewapcloud.client.data.remote.dto.AlbumResponseDto
import com.lewapcloud.client.data.remote.dto.MessageResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** One album + whether a given photo is a member of it (viewer's album sheet). */
data class AlbumMembership(
    val album: AlbumResponseDto,
    val isMember: Boolean,
)

/**
 * Owns the caller's album list (AGENTS.md §5.7) and every album mutation. A
 * Hilt singleton so the Photos-tab strip, the album detail screen and the
 * viewer's album sheet share one list; mutations refresh it so photo counts
 * and covers stay accurate.
 *
 * Albums are logical groupings: photos are stored once in `files` and never
 * moved, so deleting an album keeps its photos and deleting a photo drops it
 * from every album (server-side cascades).
 */
@Singleton
class AlbumRepository @Inject constructor(
    private val api: ApiService,
) {

    private val _albums = MutableStateFlow<List<AlbumResponseDto>>(emptyList())
    val albums: StateFlow<List<AlbumResponseDto>> = _albums.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _loadedOnce = MutableStateFlow(false)
    val loadedOnce: StateFlow<Boolean> = _loadedOnce.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val mutex = Mutex()

    /** Reloads the album list (newest first). The previous list is kept on error. */
    suspend fun refresh() = mutex.withLock {
        _loading.value = true
        _error.value = null
        val result = apiCall { api.listAlbums() }
        when (result) {
            is ApiResult.Success -> {
                _albums.value = result.data
                _loadedOnce.value = true
            }
            is ApiResult.Error -> _error.value = result.message
        }
        _loading.value = false
    }

    /** Fetches the list only if it was never loaded (cheap re-entry guard). */
    suspend fun ensureLoaded() {
        if (!_loadedOnce.value && !_loading.value) refresh()
    }

    /** The album with [id] in the cached list, or null (not loaded / gone). */
    fun albumById(id: Long): AlbumResponseDto? = _albums.value.find { it.id == id }

    suspend fun create(name: String): ApiResult<AlbumDto> {
        val result = apiCall { api.createAlbum(AlbumRequest(name)) }
        if (result is ApiResult.Success) refresh()
        return result
    }

    suspend fun rename(id: Long, name: String): ApiResult<AlbumDto> {
        val result = apiCall { api.renameAlbum(id, AlbumRequest(name)) }
        if (result is ApiResult.Success) refresh()
        return result
    }

    /** Deletes the album and its memberships; the photos themselves survive. */
    suspend fun delete(id: Long): ApiResult<MessageResponse> {
        val result = apiCall { api.deleteAlbum(id) }
        if (result is ApiResult.Success) refresh()
        return result
    }

    /** Adds [fileId] to the album — idempotent on the server, never 409. */
    suspend fun addPhoto(albumId: Long, fileId: Long): ApiResult<MessageResponse> {
        val result = apiCall { api.addPhotoToAlbum(albumId, AddAlbumPhotoRequest(fileId)) }
        if (result is ApiResult.Success) refresh()
        return result
    }

    /** Removes only the membership; the photo itself survives. */
    suspend fun removePhoto(albumId: Long, fileId: Long): ApiResult<MessageResponse> {
        val result = apiCall { api.removePhotoFromAlbum(albumId, fileId) }
        if (result is ApiResult.Success) refresh()
        return result
    }

    /**
     * Membership of [fileId] in every album, in list order. The server has no
     * "albums of a file" endpoint, so each album's first page is probed in
     * parallel (size [MEMBERSHIP_PROBE_SIZE], the server's clamp ceiling);
     * an album holding more photos than that may report a false negative —
     * adding is idempotent, so the user can still correct it.
     */
    suspend fun membershipsFor(fileId: Long): List<AlbumMembership> = coroutineScope {
        _albums.value.map { album ->
            async {
                val page = apiCall {
                    api.getAlbumPhotos(album.id, page = 0, size = MEMBERSHIP_PROBE_SIZE)
                }
                val isMember =
                    (page as? ApiResult.Success)?.data?.any { it.id == fileId } == true
                AlbumMembership(album, isMember)
            }
        }.awaitAll()
    }

    companion object {
        /** The server clamps page size to 1–200 (AGENTS.md §5.2/§5.7). */
        const val MEMBERSHIP_PROBE_SIZE = 200
    }
}