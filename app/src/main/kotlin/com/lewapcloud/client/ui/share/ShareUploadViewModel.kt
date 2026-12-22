package com.lewapcloud.client.ui.share

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SharedFile
import com.lewapcloud.client.data.local.ShareInbox
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.StreamingRequestBody
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.util.NameValidator
import com.lewapcloud.client.ui.files.Crumb
import com.lewapcloud.client.ui.files.MAX_UPLOAD_BYTES
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ShareFileStatus { PENDING, UPLOADING, DONE, SKIPPED, FAILED }

data class ShareFileUi(
    val shared: SharedFile,
    val status: ShareFileStatus = ShareFileStatus.PENDING,
    val sentBytes: Long = 0L,
    val error: String? = null,
)

/** A 409 conflict: the file exists in the target folder; the user decides. */
data class ConflictRequest(
    val fileIndex: Int,
    val originalName: String,
    val suggestedName: String,
)

data class ShareUploadUiState(
    val files: List<ShareFileUi> = emptyList(),
    val targetCrumbs: List<Crumb> = listOf(Crumb(null, "Home")),
    val pickerOpen: Boolean = false,
    val pickerFolders: List<FileItemDto> = emptyList(),
    val pickerLoading: Boolean = false,
    val conflict: ConflictRequest? = null,
    val uploading: Boolean = false,
    val message: String? = null,
    val finished: Boolean = false,
) {
    val targetParentId: Long? get() = targetCrumbs.last().id
    val canGoUp: Boolean get() = targetCrumbs.size > 1
    val allHandled: Boolean
        get() = files.isNotEmpty() &&
            files.all { it.status != ShareFileStatus.PENDING && it.status != ShareFileStatus.UPLOADING }
}

@HiltViewModel
class ShareUploadViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shareInbox: ShareInbox,
    private val api: ApiService,
) : ViewModel() {

    private val _state = MutableStateFlow(ShareUploadUiState())
    val state: StateFlow<ShareUploadUiState> = _state.asStateFlow()

    init {
        val skipped = shareInbox.skipped.value
        _state.update {
            it.copy(
                files = shareInbox.pending.value.map { f -> ShareFileUi(f) },
                message = if (skipped.isNotEmpty()) {
                    "Not shared (too large or unreadable): ${skipped.joinToString()}"
                } else {
                    null
                },
            )
        }
    }

    // --- Folder picker ---

    fun openPicker() {
        _state.update { it.copy(pickerOpen = true) }
        loadPickerFolder()
    }

    fun closePicker() = _state.update { it.copy(pickerOpen = false) }

    private fun loadPickerFolder() {
        val parentId = _state.value.targetCrumbs.last().id
        viewModelScope.launch {
            _state.update { it.copy(pickerLoading = true) }
            val result = apiCall { api.listFiles(parentId) }
            _state.update { s ->
                when (result) {
                    is ApiResult.Success -> s.copy(
                        pickerFolders = result.data.filter { it.isFolder }
                            .sortedBy { it.name.lowercase() },
                        pickerLoading = false,
                    )
                    is ApiResult.Error -> s.copy(pickerLoading = false, message = result.message)
                }
            }
        }
    }

    fun pickerOpenFolder(item: FileItemDto) {
        if (!item.isFolder) return
        _state.update { it.copy(targetCrumbs = it.targetCrumbs + Crumb(item.id, item.name)) }
        loadPickerFolder()
    }

    fun pickerGoUp() {
        if (!_state.value.canGoUp) return
        _state.update { it.copy(targetCrumbs = it.targetCrumbs.dropLast(1)) }
        loadPickerFolder()
    }

    fun pickerNavigateToCrumb(index: Int) {
        if (index >= _state.value.targetCrumbs.size - 1) return
        _state.update { it.copy(targetCrumbs = it.targetCrumbs.take(index + 1)) }
        loadPickerFolder()
    }

    fun createFolderInPicker(name: String) {
        val trimmed = name.trim()
        NameValidator.validate(trimmed)?.let { invalid ->
            _state.update { it.copy(message = invalid) }
            return
        }
        val parentId = _state.value.targetCrumbs.last().id
        viewModelScope.launch {
            val result = apiCall { api.createFolder(trimmed, parentId) }
            when (result) {
                is ApiResult.Success -> {
                    _state.update { it.copy(message = "Folder \"${result.data.name}\" created") }
                    loadPickerFolder()
                }
                is ApiResult.Error -> _state.update { it.copy(message = result.message) }
            }
        }
    }

    fun selectFolder() = _state.update { it.copy(pickerOpen = false) }

    // --- Upload ---

    fun save() {
        if (_state.value.uploading) return
        val pendingIndexes = _state.value.files.indices.filter {
            _state.value.files[it].status == ShareFileStatus.PENDING
        }
        if (pendingIndexes.isEmpty()) return
        viewModelScope.launch { uploadSequentially(pendingIndexes) }
    }

    /**
     * Uploads [indexes] one by one against the currently selected folder.
     * Stops early on a 409 conflict (the UI takes over) or when the user
     * cancels; other errors mark the file FAILED and continue.
     */
    private suspend fun uploadSequentially(indexes: List<Int>) {
        _state.update { it.copy(uploading = true, message = null) }
        for (index in indexes) {
            val file = _state.value.files[index].shared
            if (file.size > MAX_UPLOAD_BYTES) {
                updateFile(index) { it.copy(status = ShareFileStatus.FAILED, error = "Exceeds the 100 MB upload limit") }
                continue
            }
            val parentId = _state.value.targetParentId
            updateFile(index) { it.copy(status = ShareFileStatus.UPLOADING, sentBytes = 0L, error = null) }
            val part = StreamingRequestBody.asUploadPart(
                context, Uri.fromFile(file.cachedFile), file.displayName,
            ) { sent ->
                updateFile(index) { it.copy(sentBytes = sent) }
            }
            when (val result = apiCall { api.uploadFile(part, parentId) }) {
                is ApiResult.Success -> {
                    updateFile(index) { it.copy(status = ShareFileStatus.DONE) }
                    file.cachedFile.delete()
                }
                is ApiResult.Error -> if (result.code == 409) {
                    // Name clash: ask the user (rename / skip / cancel).
                    val suggestion = suggestName(file.displayName, siblingNames(parentId))
                    _state.update {
                        it.copy(
                            uploading = false,
                            conflict = ConflictRequest(index, file.displayName, suggestion),
                        )
                    }
                    return
                } else {
                    updateFile(index) { it.copy(status = ShareFileStatus.FAILED, error = result.message) }
                }
            }
        }
        finishIfDone()
    }

    /** Uploads any still-pending files (after a conflict was resolved), or finishes. */
    private suspend fun continueRemaining() {
        val remaining = _state.value.files.indices.filter {
            _state.value.files[it].status == ShareFileStatus.PENDING
        }
        if (remaining.isNotEmpty()) uploadSequentially(remaining) else finishIfDone()
    }

    /** Resolves a 409 conflict. [newName] is only used for [ConflictAction.RENAME]. */
    fun resolveConflict(action: ConflictAction, newName: String? = null) {
        val conflict = _state.value.conflict ?: return
        when (action) {
            ConflictAction.SKIP -> {
                _state.update { it.copy(conflict = null) }
                updateFile(conflict.fileIndex) { it.copy(status = ShareFileStatus.SKIPPED) }
                viewModelScope.launch { continueRemaining() }
            }
            ConflictAction.CANCEL -> {
                // Abandon the whole batch: reset the conflicted file so no row
                // is stuck showing progress, and keep the cached copies so the
                // user can retry later from the same screen.
                _state.update { it.copy(conflict = null, message = "Save cancelled") }
                updateFile(conflict.fileIndex) {
                    it.copy(status = ShareFileStatus.PENDING, sentBytes = 0L, error = null)
                }
            }
            ConflictAction.RENAME -> {
                val name = newName?.trim().orEmpty()
                NameValidator.validate(name)?.let { invalid ->
                    // Keep the dialog open so the user can fix the name.
                    _state.update { it.copy(message = invalid) }
                    return
                }
                _state.update { it.copy(conflict = null) }
                viewModelScope.launch {
                    val file = _state.value.files[conflict.fileIndex].shared
                    val parentId = _state.value.targetParentId
                    updateFile(conflict.fileIndex) {
                        it.copy(status = ShareFileStatus.UPLOADING, sentBytes = 0L, error = null)
                    }
                    val part = StreamingRequestBody.asUploadPart(
                        context, Uri.fromFile(file.cachedFile), name,
                    ) { sent ->
                        updateFile(conflict.fileIndex) { it.copy(sentBytes = sent) }
                    }
                    when (val result = apiCall { api.uploadFile(part, parentId) }) {
                        is ApiResult.Success -> {
                            updateFile(conflict.fileIndex) { it.copy(status = ShareFileStatus.DONE) }
                            file.cachedFile.delete()
                            continueRemaining()
                        }
                        is ApiResult.Error -> if (result.code == 409) {
                            // The suggested name is taken too — ask again.
                            val suggestion = suggestName(name, siblingNames(parentId))
                            updateFile(conflict.fileIndex) {
                                it.copy(status = ShareFileStatus.PENDING, sentBytes = 0L)
                            }
                            _state.update {
                                it.copy(
                                    uploading = false,
                                    conflict = ConflictRequest(conflict.fileIndex, name, suggestion),
                                )
                            }
                        } else {
                            updateFile(conflict.fileIndex) {
                                it.copy(status = ShareFileStatus.FAILED, error = result.message)
                            }
                            finishIfDone()
                        }
                    }
                }
            }
        }
    }

    private fun finishIfDone() {
        _state.update { s ->
            if (!s.allHandled) return@update s
            val saved = s.files.count { it.status == ShareFileStatus.DONE }
            val skipped = s.files.count { it.status == ShareFileStatus.SKIPPED }
            val failed = s.files.count { it.status == ShareFileStatus.FAILED }
            val summary = buildString {
                append("Saved $saved")
                if (skipped > 0) append(", skipped $skipped")
                if (failed > 0) append(", failed $failed")
            }
            s.copy(uploading = false, finished = true, message = summary)
        }
        if (_state.value.finished) shareInbox.clear()
    }

    private fun updateFile(index: Int, transform: (ShareFileUi) -> ShareFileUi) =
        _state.update { s ->
            s.copy(files = s.files.toMutableList().also { it[index] = transform(it[index]) })
        }

    private suspend fun siblingNames(parentId: Long?): Set<String> {
        val result = apiCall { api.listFiles(parentId) }
        return (result as? ApiResult.Success)?.data?.map { it.name }?.toSet() ?: emptySet()
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /** Leaves the flow without uploading (e.g. everything was skipped). */
    fun dismiss() {
        shareInbox.clear()
        _state.update { it.copy(finished = true) }
    }

    companion object {
        /** Next free "name (1).ext" style name that is not in [existing]. */
        fun suggestName(name: String, existing: Set<String>): String {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var n = 1
            while (true) {
                val candidate = "$base ($n)$ext"
                if (candidate !in existing && NameValidator.validate(candidate) == null) return candidate
                n++
                if (n > 1000) return "$base (copy)$ext" // pathological fallback
            }
        }
    }
}

enum class ConflictAction { RENAME, SKIP, CANCEL }
