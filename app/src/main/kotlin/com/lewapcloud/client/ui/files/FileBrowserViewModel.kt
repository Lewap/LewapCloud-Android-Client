package com.lewapcloud.client.ui.files

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.StreamingRequestBody
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.data.remote.dto.RenameRequest
import com.lewapcloud.client.util.DownloadProgress
import com.lewapcloud.client.util.FileDownloader
import com.lewapcloud.client.util.FileOpener
import com.lewapcloud.client.util.NameValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Server-side upload limit (AGENTS.md §5.2 / §7). */
const val MAX_UPLOAD_BYTES = 100L * 1024 * 1024

data class UploadProgress(
    val name: String,
    val sentBytes: Long,
    val totalBytes: Long,
)

/** One breadcrumb entry; id == null means the root folder. */
data class Crumb(val id: Long?, val name: String)

data class FileBrowserUiState(
    val items: List<FileItemDto> = emptyList(),
    val crumbs: List<Crumb> = listOf(Crumb(null, "Home")),
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val uploadProgress: UploadProgress? = null,
    val downloadProgress: DownloadProgress? = null,
    val openingFile: Boolean = false,
    /** Ids of files selected for batch download; non-empty = selection mode. */
    val selection: Set<Long> = emptySet(),
) {
    val currentParentId: Long? get() = crumbs.last().id
    val canGoUp: Boolean get() = crumbs.size > 1
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val selectedFiles: List<FileItemDto> get() = items.filter { it.id in selection && !it.isFolder }
}

@HiltViewModel
class FileBrowserViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ApiService,
    private val fileOpener: FileOpener,
    private val fileDownloader: FileDownloader,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow(FileBrowserUiState())
    val state: StateFlow<FileBrowserUiState> = _state.asStateFlow()

    /**
     * The in-flight folder listing. Cancelled whenever a newer navigation
     * supersedes it, so a slow response for an older folder can't overwrite
     * the current one (out-of-order guard).
     */
    private var loadJob: Job? = null

    /**
     * ADMIN role gates the admin entry points (the file-browser "Backup"
     * menu item). The server enforces admin rights anyway — hiding is UX.
     */
    val isAdmin: StateFlow<Boolean> = sessionManager.session
        .map { it?.role == "ADMIN" }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            sessionManager.session.value?.role == "ADMIN",
        )

    init {
        refresh()
    }

    fun refresh() {
        val parentId = _state.value.currentParentId
        // Cancel any in-flight listing so a slow response for an older folder
        // can't land after we've already navigated somewhere else.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = apiCall { api.listFiles(parentId) }
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(
                        items = result.data.sortedWith(fileComparator),
                        loading = false,
                    )
                    is ApiResult.Error -> s.copy(loading = false, error = result.message)
                }
            }
        }
    }

    fun openFolder(item: FileItemDto) {
        if (!item.isFolder) return
        // Clear the old listing so stale rows are neither shown nor tappable
        // while the new folder loads. Otherwise fast taps on the still-visible
        // rows of the previous folder append duplicate crumbs (e.g.
        // Home / Documents / Documents / …) before the server responds.
        _state.update {
            it.copy(
                crumbs = it.crumbs + Crumb(item.id, item.name),
                items = emptyList(),
                selection = emptySet(),
            )
        }
        refresh()
    }

    /** Navigate back to the breadcrumb at [index] (0 = root). */
    fun navigateToCrumb(index: Int) {
        if (index >= _state.value.crumbs.size - 1) return
        _state.update {
            it.copy(crumbs = it.crumbs.take(index + 1), items = emptyList(), selection = emptySet())
        }
        refresh()
    }

    /** @return true when the stack was popped (caller should not exit). */
    fun goUp(): Boolean {
        if (!_state.value.canGoUp) return false
        _state.update {
            it.copy(crumbs = it.crumbs.dropLast(1), items = emptyList(), selection = emptySet())
        }
        refresh()
        return true
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        NameValidator.validate(trimmed)?.let { invalid ->
            _state.update { it.copy(message = invalid) }
            return
        }
        val parentId = _state.value.currentParentId
        viewModelScope.launch {
            val result = apiCall { api.createFolder(trimmed, parentId) }
            when (result) {
                is ApiResult.Success -> {
                    _state.update { it.copy(message = "Folder \"${result.data.name}\" created") }
                    refresh()
                }
                is ApiResult.Error -> _state.update { it.copy(message = result.message) }
            }
        }
    }

    fun upload(uri: Uri) {
        val name = StreamingRequestBody.displayName(context, uri)
        val size = StreamingRequestBody.size(context, uri)
        if (size > MAX_UPLOAD_BYTES) {
            _state.update { it.copy(message = "\"$name\" exceeds the 100 MB upload limit") }
            return
        }
        val parentId = _state.value.currentParentId
        viewModelScope.launch {
            _state.update { it.copy(uploadProgress = UploadProgress(name, 0L, size)) }
            val part = StreamingRequestBody.asUploadPart(context, uri) { sent ->
                _state.update { s ->
                    s.copy(uploadProgress = s.uploadProgress?.copy(sentBytes = sent))
                }
            }
            val result = apiCall { api.uploadFile(part, parentId) }
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(
                        uploadProgress = null,
                        message = "Uploaded \"${result.data.name}\"",
                    )
                    is ApiResult.Error -> s.copy(uploadProgress = null, message = result.message)
                }
            }
            if (result is ApiResult.Success) refresh()
        }
    }

    fun rename(item: FileItemDto, newName: String) {
        val trimmed = newName.trim()
        if (trimmed == item.name) return
        NameValidator.validate(trimmed)?.let { invalid ->
            _state.update { it.copy(message = invalid) }
            return
        }
        viewModelScope.launch {
            val result = apiCall { api.renameFile(item.id, RenameRequest(trimmed)) }
            when (result) {
                is ApiResult.Success -> {
                    _state.update { it.copy(message = "Renamed to \"${result.data.name}\"") }
                    refresh()
                }
                is ApiResult.Error -> _state.update { it.copy(message = result.message) }
            }
        }
    }

    fun delete(item: FileItemDto) {
        viewModelScope.launch {
            val result = apiCall { api.deleteFile(item.id) }
            when (result) {
                is ApiResult.Success -> {
                    _state.update { it.copy(message = "Deleted \"${item.name}\"") }
                    refresh()
                }
                is ApiResult.Error -> _state.update { it.copy(message = result.message) }
            }
        }
    }

    fun open(item: FileItemDto) {
        if (item.isFolder) return
        viewModelScope.launch {
            _state.update { it.copy(openingFile = true) }
            val result = fileOpener.downloadAndOpen(item.id, item.name, item.mimeType)
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(openingFile = false)
                    is ApiResult.Error -> s.copy(openingFile = false, message = result.message)
                }
            }
        }
    }

    /**
     * Saves [items] to the device's Downloads folder, one after another
     * (single foreground download at a time). Folders are skipped. Ignored
     * while another batch is in flight.
     */
    fun downloadAll(items: List<FileItemDto>) {
        val files = items.filter { !it.isFolder }
        if (files.isEmpty()) return
        if (_state.value.downloadProgress != null) return
        viewModelScope.launch {
            var saved = 0
            var lastError: String? = null
            files.forEachIndexed { index, item ->
                _state.update {
                    it.copy(
                        downloadProgress = DownloadProgress(item.name, 0L, item.size, index + 1, files.size)
                    )
                }
                val result = fileDownloader.download(item) { sent, total ->
                    _state.update { s ->
                        s.copy(downloadProgress = s.downloadProgress?.copy(sentBytes = sent, totalBytes = total))
                    }
                }
                when (result) {
                    is ApiResult.Success -> saved++
                    is ApiResult.Error -> lastError = result.message
                }
            }
            _state.update { s ->
                val message = when {
                    lastError != null && saved == 0 -> lastError
                    lastError != null -> "Saved $saved of ${files.size} files — last error: $lastError"
                    files.size == 1 -> "Saved \"${files[0].name}\" to Downloads"
                    else -> "Saved $saved files to Downloads"
                }
                s.copy(downloadProgress = null, message = message, selection = emptySet())
            }
        }
    }

    /** Toggles [item] in the selection (files only); empties the set to exit selection mode. */
    fun toggleSelection(item: FileItemDto) {
        if (item.isFolder) return
        _state.update { s ->
            val selection = if (item.id in s.selection) s.selection - item.id else s.selection + item.id
            s.copy(selection = selection)
        }
    }

    fun selectAllFiles() {
        _state.update { s -> s.copy(selection = s.items.filter { !it.isFolder }.map { it.id }.toSet()) }
    }

    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        /** Folders first, then case-insensitive name order (AGENTS.md §8 conventions). */
        val fileComparator: Comparator<FileItemDto> =
            compareByDescending<FileItemDto> { it.isFolder }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
}