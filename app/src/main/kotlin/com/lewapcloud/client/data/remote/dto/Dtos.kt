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