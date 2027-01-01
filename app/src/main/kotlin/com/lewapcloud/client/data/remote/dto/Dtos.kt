package com.lewapcloud.client.data.remote.dto

import kotlinx.serialization.Serializable

/** Mirrors the server's FileItem JSON (see AGENTS.md §4). */
@Serializable
data class FileItemDto(
    val id: Long,
    val userId: Long,
    val name: String,
    val path: String,
    val fileType: String,
    val size: Long,
    val mimeType: String? = null,
    val storageName: String? = null,
    val createdAt: String,
    val updatedAt: String,
    val isFolder: Boolean,
    val parentId: Long? = null,
)

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class LoginResponse(
    val message: String,
    val sessionToken: String,
    val userId: Long,
    val username: String,
    val role: String,
)

/** GET /api/auth/validate always answers 200; check `valid`. */
@Serializable
data class ValidateResponse(
    val valid: Boolean,
    val userId: Long? = null,
    val username: String? = null,
    val role: String? = null,
)

@Serializable
data class RefreshResponse(val sessionToken: String, val userId: Long)

@Serializable
data class MessageResponse(val message: String)

@Serializable
data class RenameRequest(val name: String)

/** Uniform error body for every non-2xx response (AGENTS.md §3). */
@Serializable
data class ApiErrorResponse(val error: String)

@Serializable
data class UserDto(
    val id: Long,
    val username: String,
    val role: String,
    val createdAt: String,
)

// --- Admin: backup (AGENTS.md §5.6) ---

/** GET /api/admin/backup/status — scheduler state + per-target backup state. */
@Serializable
data class BackupStatusDto(
    val schedulerEnabled: Boolean,
    val running: Boolean,
    val checkIntervalMs: Long,
    val backupIntervalMs: Long,
    val keepSnapshots: Int,
    val targets: List<BackupTargetStatusDto> = emptyList(),
)

/**
 * Per-target state inside [BackupStatusDto]; merged onto the target records
 * from GET /targets by `name` (same as the web GUI).
 */
@Serializable
data class BackupTargetStatusDto(
    val name: String,
    val host: String,
    val port: Int,
    val enabled: Boolean,
    /** null = never probed. */
    val lastProbeOk: Boolean? = null,
    val lastProbeAt: String? = null,
    val lastSuccess: String? = null,
    val lastError: String? = null,
    val lastErrorAt: String? = null,
)

/** A backup target record (GET /api/admin/backup/targets). */
@Serializable
data class BackupTargetDto(
    val id: Long,
    val name: String,
    val host: String,
    val port: Int,
    val user: String,
    val keyPath: String? = null,
    val remotePath: String,
    val enabled: Boolean,
)

/**
 * POST/PUT body for target create/update. The name keys the backup state and
 * remote snapshots, so it is immutable on PUT (the server rejects changes).
 */
@Serializable
data class BackupTargetRequest(
    val name: String,
    val host: String,
    val port: Int,
    val user: String,
    val keyPath: String,
    val remotePath: String,
    val enabled: Boolean,
)

/**
 * POST /api/admin/backup/targets/{id}/test — the reachability probe result.
 * Note: on failure the body is `{"ok": false, "error": "..."}`, NOT the
 * uniform `{"error": ...}` shape (AGENTS.md §3 exception).
 */
@Serializable
data class BackupTestResponse(
    val ok: Boolean,
    val error: String? = null,
)

// --- Albums (AGENTS.md §5.7) ---

/** GET /api/albums item — album metadata with photo count and cover. */
@Serializable
data class AlbumResponseDto(
    val id: Long,
    val name: String,
    val photoCount: Int,
    /** Most recently added photo's id (render via the thumbnail endpoint); null when empty. */
    val coverFileId: Long? = null,
    val createdAt: String,
)

/** Album entity returned by POST/PUT /api/albums (create/rename). */
@Serializable
data class AlbumDto(
    val id: Long,
    val userId: Long,
    val name: String,
    val createdAt: String,
    val updatedAt: String,
)

/** Body for album create/rename (POST/PUT /api/albums). */
@Serializable
data class AlbumRequest(val name: String)

/** Body for POST /api/albums/{id}/photos — add a photo to an album. */
@Serializable
data class AddAlbumPhotoRequest(val fileId: Long)