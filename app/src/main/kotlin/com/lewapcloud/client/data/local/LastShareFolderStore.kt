package com.lewapcloud.client.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers the folder the user last saved shared files into, so the next
 * share starts there (like other cloud apps do).
 *
 * Stored as the folder-ID path from root ("12/34/56") rather than names, so
 * breadcrumb labels can be re-resolved on restore and a deleted/moved folder
 * is detected and falls back to root.
 */
@Singleton
class LastShareFolderStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private val pathKey = stringPreferencesKey("last_share_folder_path")

    /** Folder IDs from root (exclusive) to the last used folder; empty = root. */
    suspend fun load(): List<Long> =
        dataStore.data.map { prefs -> prefs[pathKey] ?: "" }.first()
            .split('/').filter { it.isNotBlank() }.mapNotNull { it.toLongOrNull() }

    suspend fun save(folderIdPath: List<Long>) {
        dataStore.edit { prefs -> prefs[pathKey] = folderIdPath.joinToString("/") }
    }
}