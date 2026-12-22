package com.lewapcloud.client.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.util.DownloadProgress
import com.lewapcloud.client.util.FileDownloader
import com.lewapcloud.client.util.FileOpener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val results: List<FileItemDto> = emptyList(),
    val searched: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val downloadProgress: DownloadProgress? = null,
    /** Ids of files selected for batch download; non-empty = selection mode. */
    val selection: Set<Long> = emptySet(),
) {
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val selectedFiles: List<FileItemDto> get() = results.filter { it.id in selection && !it.isFolder }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val api: ApiService,
    private val fileOpener: FileOpener,
    private val fileDownloader: FileDownloader,
) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    fun onQueryChange(value: String) = _state.update { it.copy(query = value) }

    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, selection = emptySet()) }
            val result = apiCall { api.search(query) }
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(
                        results = result.data.sortedWith(
                            compareByDescending<FileItemDto> { it.isFolder }
                                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                        ),
                        searched = true,
                        loading = false,
                    )
                    is ApiResult.Error -> s.copy(searched = true, loading = false, error = result.message)
                }
            }
        }
    }

    fun open(item: FileItemDto) {
        if (item.isFolder) return
        viewModelScope.launch {
            val result = fileOpener.downloadAndOpen(item.id, item.name, item.mimeType)
            if (result is ApiResult.Error) {
                _state.update { it.copy(error = result.message) }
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
        _state.update { s -> s.copy(selection = s.results.filter { !it.isFolder }.map { it.id }.toSet()) }
    }

    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}