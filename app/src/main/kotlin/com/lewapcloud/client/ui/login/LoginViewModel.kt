package com.lewapcloud.client.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lewapcloud.client.data.local.SessionManager
import com.lewapcloud.client.data.local.ShareInbox
import com.lewapcloud.client.data.remote.ApiService
import com.lewapcloud.client.data.remote.ApiResult
import com.lewapcloud.client.data.remote.apiCall
import com.lewapcloud.client.data.remote.dto.LoginRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val api: ApiService,
    private val sessionManager: SessionManager,
    private val shareInbox: ShareInbox,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    val session: StateFlow<SessionManager.Session?> = sessionManager.session

    /** Where to go after a successful login: the share-upload flow when
     *  files were shared into the app, otherwise the file browser. */
    fun postLoginTarget(): String =
        if (shareInbox.pending.value.isNotEmpty()) "share_upload" else "files"

    fun onUsernameChange(value: String) = _state.update { it.copy(username = value, error = null) }
    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null) }

    fun login() {
        val current = _state.value
        if (current.loading) return
        if (current.username.isBlank() || current.password.isBlank()) {
            _state.update { it.copy(error = "Enter username and password") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = apiCall { api.login(LoginRequest(current.username.trim(), current.password)) }
            when (result) {
                is ApiResult.Success -> {
                    sessionManager.saveLogin(result.data)
                    _state.update { it.copy(loading = false, password = "") }
                }
                is ApiResult.Error -> _state.update { it.copy(loading = false, error = result.message) }
            }
        }
    }
}