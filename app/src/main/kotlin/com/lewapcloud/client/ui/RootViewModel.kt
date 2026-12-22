package com.lewapcloud.client.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.local.ShareInbox
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.apiCall
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val shareInbox: ShareInbox,
    private val api: ApiService,
) : ViewModel() {

    val session: StateFlow<SessionManager.Session?> = sessionManager.session
        .stateIn(viewModelScope, SharingStarted.Eagerly, sessionManager.session.value)

    val isLoaded: StateFlow<Boolean> = sessionManager.isLoaded
        .stateIn(viewModelScope, SharingStarted.Eagerly, sessionManager.isLoaded.value)

    /**
     * Waits for the persisted state to load, then validates the stored
     * session against the server (AGENTS.md §5.1 / §7). Clears the session
     * when the server says it is not valid.
     */
    suspend fun awaitLoadedAndValidated() {
        sessionManager.isLoaded.first { it }
        if (sessionManager.token != null) {
            val result = apiCall { api.validate() }
            val valid = (result as? ApiResult.Success)?.data?.valid == true
            if (!valid) sessionManager.clearSession()
        }
        // Copy any files received via ACTION_SEND into the cache now, while
        // the URI grants are still alive (the upload itself may wait for login).
        shareInbox.ingestPending()
    }

    /** True when files were shared into the app and are waiting to be uploaded. */
    fun hasPendingShares(): Boolean = shareInbox.pending.value.isNotEmpty()
}