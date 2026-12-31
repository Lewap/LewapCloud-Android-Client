package com.lewapcloud.client.ui.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.BackupStatusDto
import com.lewapcloud.client.data.remote.dto.BackupTargetDto
import com.lewapcloud.client.data.remote.dto.BackupTargetRequest
import com.lewapcloud.client.data.remote.dto.BackupTargetStatusDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One target record merged with its per-target state from /status (by name). */
data class BackupTargetRow(
    val target: BackupTargetDto,
    /** null when the target has no state entry yet (never probed/run). */
    val state: BackupTargetStatusDto?,
)

data class BackupUiState(
    val loading: Boolean = false,
    val status: BackupStatusDto? = null,
    val rows: List<BackupTargetRow> = emptyList(),
    val message: String? = null,
    /** True while a run/test/save/delete action is in flight. */
    val busy: Boolean = false,
)

/**
 * Admin backup screen state (AGENTS.md §5.6). Mirrors the web GUI's backup
 * panel: loads /status + /targets in parallel, merges the per-target state
 * onto the target records by name, and re-polls /status every 5 s while the
 * screen is resumed.
 */
@HiltViewModel
class BackupViewModel @Inject constructor(
    private val api: ApiService,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    init {
        load()
    }

    /** Fetches /status + /targets in parallel and refreshes the merged rows. */
    fun load() = fetch(notifyErrors = true)

    /** Polling variant: connection errors stay silent (like the web GUI). */
    private fun poll() = fetch(notifyErrors = false)

    private fun fetch(notifyErrors: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val (statusResult, targetsResult) = coroutineScope {
                val status = async { apiCall { api.getBackupStatus() } }
                val targets = async { apiCall { api.listBackupTargets() } }
                status.await() to targets.await()
            }
            val status = (statusResult as? ApiResult.Success)?.data
            val targets = (targetsResult as? ApiResult.Success)?.data
            val error = when {
                statusResult is ApiResult.Error -> statusResult.message
                targetsResult is ApiResult.Error -> targetsResult.message
                else -> null
            }
            _state.update { s ->
                if (status != null) {
                    val stateByName = status.targets.associateBy { it.name }
                    s.copy(
                        loading = false,
                        status = status,
                        rows = (targets ?: emptyList()).map { BackupTargetRow(it, stateByName[it.name]) },
                        message = if (notifyErrors && error != null) error else s.message,
                    )
                } else {
                    s.copy(
                        loading = false,
                        message = if (notifyErrors && error != null) error else s.message,
                    )
                }
            }
        }
    }

    /**
     * Starts the 5 s /status polling loop. The screen calls this on resume
     * and [stopPolling] on pause; logout also stops it (the session guard
     * pops the screen and the ViewModel is cleared).
     */
    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                poll()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** Triggers a run on all targets, or on [target] when given (202 = started). */
    fun runNow(target: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = apiCall { api.runBackup(target) }
            when (result) {
                is ApiResult.Success -> {
                    val message = if (target != null) {
                        "Backup run started for \"$target\""
                    } else {
                        "Backup run started"
                    }
                    _state.update { it.copy(busy = false, message = message) }
                    load()
                }
                is ApiResult.Error -> _state.update { it.copy(busy = false, message = result.message) }
            }
        }
    }

    /** Immediate reachability probe; the result is recorded in the backup state. */
    fun testTarget(id: Long) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = apiCall { api.testBackupTarget(id) }
            when (result) {
                is ApiResult.Success -> {
                    val data = result.data
                    val message = if (data.ok) "Target is reachable" else (data.error ?: "Target unreachable")
                    _state.update { it.copy(busy = false, message = message) }
                    load()
                }
                is ApiResult.Error -> _state.update { it.copy(busy = false, message = result.message) }
            }
        }
    }

    /** Creates (editId == null) or updates a target after client-side validation. */
    fun saveTarget(request: BackupTargetRequest, editId: Long? = null) {
        val invalid = validateTarget(request, isCreate = editId == null)
        if (invalid != null) {
            _state.update { it.copy(message = invalid) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = if (editId != null) {
                apiCall { api.updateBackupTarget(editId, request) }
            } else {
                apiCall { api.createBackupTarget(request) }
            }
            when (result) {
                is ApiResult.Success -> {
                    val verb = if (editId != null) "updated" else "added"
                    _state.update {
                        it.copy(busy = false, message = "Backup target \"${result.data.name}\" $verb")
                    }
                    load()
                }
                is ApiResult.Error -> _state.update { it.copy(busy = false, message = result.message) }
            }
        }
    }

    /** Deletes a target; its saved state is removed, remote files are NOT. */
    fun deleteTarget(id: Long, name: String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = apiCall { api.deleteBackupTarget(id) }
            when (result) {
                is ApiResult.Success -> {
                    _state.update { it.copy(busy = false, message = "Deleted backup target \"$name\"") }
                    load()
                }
                is ApiResult.Error -> _state.update { it.copy(busy = false, message = result.message) }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        private const val POLL_INTERVAL_MS = 5_000L

        /**
         * Client-side pre-validation mirroring the server's BackupTargetService
         * rules exactly (AGENTS.md §7: pre-validate for better UX, the server
         * stays the source of truth). Returns a human-readable error, or null
         * when valid.
         */
        fun validateTarget(request: BackupTargetRequest, isCreate: Boolean): String? {
            if (isCreate) {
                requireNoWhitespace(request.name, "name")?.let { return it }
                if (request.name.isBlank()) return "Backup target name is required"
                if (request.name.trim().length > 255) {
                    return "Backup target name must be at most 255 characters"
                }
            }
            requireNoWhitespace(request.host, "host")?.let { return it }
            if (request.host.isBlank()) return "Backup target host is required"
            if (request.port < 1 || request.port > 65535) {
                return "Backup target port must be between 1 and 65535"
            }
            requireNoWhitespace(request.user, "user")?.let { return it }
            if (request.user.isBlank()) return "Backup target user is required"
            if (request.keyPath.isNotBlank()) {
                requireNoWhitespace(request.keyPath, "key path")?.let { return it }
            }
            requireNoWhitespace(request.remotePath, "remote path")?.let { return it }
            if (request.remotePath.isBlank()) return "Backup target remote path is required"
            if (!request.remotePath.trim().startsWith("/")) {
                return "Backup target remote path must be absolute (start with '/')"
            }
            return null
        }

        /**
         * Rejects values containing whitespace or control characters: the
         * server interpolates them into rsync/ssh argument strings.
         */
        private fun requireNoWhitespace(value: String, field: String): String? =
            if (value.any { it.isWhitespace() || it.isISOControl() }) {
                "Backup target $field must not contain spaces or control characters"
            } else {
                null
            }
    }
}