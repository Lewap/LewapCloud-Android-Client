package com.lewapcloud.client.util

/**
 * Client-side mirror of the server's FileNameValidator (AGENTS.md §5.5).
 * Pre-validates for better UX; the server remains the source of truth.
 *
 * @return an error message, or null when the name is acceptable.
 */
object NameValidator {
    const val MAX_LENGTH = 255

    fun validate(name: String): String? = when {
        name.isBlank() -> "Name cannot be blank"
        name.length > MAX_LENGTH -> "Name must be at most $MAX_LENGTH characters"
        name.contains('/') || name.contains('\\') -> "Name cannot contain / or \\"
        name == "." || name == ".." -> "Invalid name"
        name.any { it.code < 32 || it.code == 127 } -> "Name cannot contain control characters"
        else -> null
    }
}