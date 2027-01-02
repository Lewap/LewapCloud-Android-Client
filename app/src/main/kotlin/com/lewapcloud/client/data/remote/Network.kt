package com.lewapcloud.client.data.remote

import com.lewapcloud.client.data.remote.dto.ApiErrorResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import retrofit2.HttpException

/**
 * Rewrites every request's scheme/host/port to the user-configured server
 * URL (path and query are preserved). Lets a single Retrofit instance
 * follow server-URL changes without being rebuilt.
 */
class DynamicBaseUrlInterceptor(
    private val serverUrlProvider: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val server: HttpUrl = serverUrlProvider().trim().toHttpUrlOrNull()
            ?: return chain.proceed(original)
        val newUrl = original.url.newBuilder()
            .scheme(server.scheme)
            .host(server.host)
            .port(server.port)
            .build()
        return chain.proceed(original.newBuilder().url(newUrl).build())
    }
}

/**
 * Attaches `Authorization: Bearer <token>` to every request and, on a 401
 * from a secured endpoint, clears the session so the UI can fall back to
 * the login screen (AGENTS.md §7). Login/logout/validate paths are exempt:
 * a 401 there means bad credentials, not an expired session.
 */
class AuthInterceptor(
    private val tokenProvider: () -> String?,
    private val onUnauthorized: () -> Unit,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = tokenProvider()
        val authenticated = if (token != null) {
            request.newBuilder().header("Authorization", "Bearer $token").build()
        } else {
            request
        }
        val response = chain.proceed(authenticated)
        val isAuthEndpoint = request.url.encodedPath.startsWith("api/auth/")
        if (response.code == 401 && !isAuthEndpoint) {
            onUnauthorized()
        }
        return response
    }
}

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Error(val message: String, val code: Int? = null) : ApiResult<Nothing>
}

private val errorJson = Json { ignoreUnknownKeys = true }

/** Runs an API call and maps failures to a human-readable message. */
suspend fun <T> apiCall(block: suspend () -> T): ApiResult<T> = try {
    ApiResult.Success(block())
} catch (e: CancellationException) {
    // Never swallow cancellation: doing so would break structured concurrency
    // and let a cancelled (superseded) fetch still write stale state.
    throw e
} catch (e: HttpException) {
    ApiResult.Error(httpErrorMessage(e), e.code())
} catch (e: java.io.IOException) {
    ApiResult.Error("Cannot reach the server. Check the server URL and your connection.")
} catch (e: Exception) {
    ApiResult.Error(e.message ?: "Unexpected error")
}

private fun httpErrorMessage(e: HttpException): String {
    if (e.code() == 401) return "Session expired — please log in again."
    return apiErrorMessage(e.response()?.errorBody()?.string(), "Request failed (HTTP ${e.code()})")
}

/**
 * Parses the uniform `{"error": ...}` body (AGENTS.md §3) of a non-2xx
 * response. Used for endpoints that return `Response<T>` (Retrofit does not
 * throw [HttpException] for those), e.g. the download endpoint.
 */
internal fun apiErrorMessage(body: String?, fallback: String): String {
    if (body != null) {
        try {
            val parsed = errorJson.decodeFromString<ApiErrorResponse>(body)
            if (parsed.error.isNotBlank()) return parsed.error
        } catch (_: Exception) {
            // fall through to the generic message
        }
    }
    return fallback
}