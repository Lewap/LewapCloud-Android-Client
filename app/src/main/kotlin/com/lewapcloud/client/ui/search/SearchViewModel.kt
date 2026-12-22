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
)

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
            _state.update { it.copy(loading = true, error = null) }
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
}