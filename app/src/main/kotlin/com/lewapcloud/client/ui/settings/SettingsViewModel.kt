package com.lewapcloud.client.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.apiCall
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

data class SettingsUiState(
    val serverUrl: String = "",
    val saved: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val api: ApiService,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState(serverUrl = sessionManager.serverUrl.value))
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    val session: StateFlow<SessionManager.Session?> = sessionManager.session
        .stateIn(viewModelScope, SharingStarted.Eagerly, sessionManager.session.value)

    fun onServerUrlChange(value: String) =
        _state.update { it.copy(serverUrl = value, error = null, saved = false) }

    fun saveServerUrl() {
        val url = _state.value.serverUrl.trim()
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null || (parsed.scheme != "https" && parsed.scheme != "http")) {
            _state.update { it.copy(error = "Enter a valid URL, e.g. https://192.168.1.50:8082") }
            return
        }
        viewModelScope.launch {
            sessionManager.updateServerUrl(url)
            _state.update { it.copy(saved = true, error = null) }
        }
    }

    fun logout() {
        viewModelScope.launch {
            // Best effort: tell the server, then always clear locally.
            apiCall { api.logout() }
            sessionManager.clearSession()
        }
    }
}