package com.lewapcloud.client.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lewapcloud.client.data.remote.dto.LoginResponse
import com.lewapcloud.client.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the persisted server URL and session credentials.
 *
 * The token is kept in memory ([session]) so the OkHttp interceptor can read
 * it synchronously on every request; DataStore is the durable copy.
 */
@Singleton
class SessionManager @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @ApplicationScope private val scope: CoroutineScope,
) {
    data class Session(
        val token: String,
        val userId: Long,
        val username: String,
        val role: String,
    )

    companion object {
        const val DEFAULT_SERVER_URL = "https://localhost:8082"

        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_TOKEN = stringPreferencesKey("session_token")
        private val KEY_USER_ID = longPreferencesKey("user_id")
        private val KEY_USERNAME = stringPreferencesKey("username")
        private val KEY_ROLE = stringPreferencesKey("role")
    }

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _serverUrl = MutableStateFlow(DEFAULT_SERVER_URL)
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    /** True once the initial DataStore read has completed. */
    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    val token: String? get() = _session.value?.token

    init {
        scope.launch {
            val prefs = dataStore.data.first()
            _serverUrl.value = prefs[KEY_SERVER_URL] ?: DEFAULT_SERVER_URL
            val token = prefs[KEY_TOKEN]
            if (!token.isNullOrBlank()) {
                _session.value = Session(
                    token = token,
                    userId = prefs[KEY_USER_ID] ?: 0L,
                    username = prefs[KEY_USERNAME] ?: "",
                    role = prefs[KEY_ROLE] ?: "USER",
                )
            }
            _isLoaded.value = true
        }
    }

    suspend fun saveLogin(response: LoginResponse) {
        dataStore.edit { prefs ->
            prefs[KEY_TOKEN] = response.sessionToken
            prefs[KEY_USER_ID] = response.userId
            prefs[KEY_USERNAME] = response.username
            prefs[KEY_ROLE] = response.role
        }
        _session.value = Session(
            token = response.sessionToken,
            userId = response.userId,
            username = response.username,
            role = response.role,
        )
    }

    /** Token rotation: /api/auth/refresh returns a NEW token (AGENTS.md §5.1). */
    suspend fun replaceToken(newToken: String) {
        dataStore.edit { it[KEY_TOKEN] = newToken }
        _session.value = _session.value?.copy(token = newToken)
    }

    suspend fun updateServerUrl(url: String) {
        dataStore.edit { it[KEY_SERVER_URL] = url.trim().trimEnd('/') }
        _serverUrl.value = url.trim().trimEnd('/')
    }

    /** Drops credentials but keeps the configured server URL. */
    fun clearSession() {
        scope.launch {
            dataStore.edit { prefs ->
                prefs.remove(KEY_TOKEN)
                prefs.remove(KEY_USER_ID)
                prefs.remove(KEY_USERNAME)
                prefs.remove(KEY_ROLE)
            }
        }
        _session.value = null
    }
}