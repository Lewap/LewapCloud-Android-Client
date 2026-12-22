package com.lewapcloud.client.ui.files

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
) {
    val currentParentId: Long? get() = crumbs.last().id
    val canGoUp: Boolean get() = crumbs.size > 1
}

@HiltViewModel
class FileBrowserViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ApiService,
    private val fileOpener: FileOpener,
    private val fileDownloader: FileDownloader,
) : ViewModel() {

    private val _state = MutableStateFlow(FileBrowserUiState())
    val state: StateFlow<FileBrowserUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        val parentId = _state.value.currentParentId
        viewModelScope.launch {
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
        _state.update { it.copy(crumbs = it.crumbs + Crumb(item.id, item.name)) }
        refresh()
    }

    /** Navigate back to the breadcrumb at [index] (0 = root). */
    fun navigateToCrumb(index: Int) {
        if (index >= _state.value.crumbs.size - 1) return
        _state.update { it.copy(crumbs = it.crumbs.take(index + 1)) }
        refresh()
    }

    /** @return true when the stack was popped (caller should not exit). */
    fun goUp(): Boolean {
        if (!_state.value.canGoUp) return false
        _state.update { it.copy(crumbs = it.crumbs.dropLast(1)) }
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
     * Saves [item] to the device's Downloads folder. Ignored while another
     * download is in flight (single foreground download at a time).
     */
    fun download(item: FileItemDto) {
        if (item.isFolder) return
        if (_state.value.downloadProgress != null) return
        val name = item.name
        viewModelScope.launch {
            _state.update { it.copy(downloadProgress = DownloadProgress(name, 0L, item.size)) }
            val result = fileDownloader.download(item) { sent, total ->
                _state.update { s ->
                    s.copy(downloadProgress = s.downloadProgress?.copy(sentBytes = sent, totalBytes = total))
                }
            }
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(downloadProgress = null, message = "Saved \"$name\" to Downloads")
                    is ApiResult.Error -> s.copy(downloadProgress = null, message = result.message)
                }
            }
        }
    }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        /** Folders first, then case-insensitive name order (AGENTS.md §8 conventions). */
        val fileComparator: Comparator<FileItemDto> =
            compareByDescending<FileItemDto> { it.isFolder }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
}