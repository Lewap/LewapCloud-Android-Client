package com.lewapcloud.client.data.remote

import com.lewapcloud.client.data.remote.dto.FileItemDto
import com.lewapcloud.client.data.remote.dto.LoginRequest
import com.lewapcloud.client.data.remote.dto.LoginResponse
import com.lewapcloud.client.data.remote.dto.MessageResponse
import com.lewapcloud.client.data.remote.dto.RefreshResponse
import com.lewapcloud.client.data.remote.dto.RenameRequest
import com.lewapcloud.client.data.remote.dto.ValidateResponse
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The full LewapCloud REST contract (AGENTS.md §5). The base URL is
 * rewritten per-request by DynamicBaseUrlInterceptor, so the Retrofit
 * baseUrl is a placeholder.
 */
interface ApiService {

    // --- Auth (public except where a token is required) ---

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    @POST("api/auth/logout")
    suspend fun logout(): MessageResponse

    @POST("api/auth/refresh")
    suspend fun refresh(): RefreshResponse

    @GET("api/auth/validate")
    suspend fun validate(): ValidateResponse

    // --- Files ---

    @GET("api/files")
    suspend fun listFiles(
        @Query("parentId") parentId: Long?,
        @Query("ownerId") ownerId: Long? = null,
    ): List<FileItemDto>

    @GET("api/files/root")
    suspend fun listRootFiles(@Query("ownerId") ownerId: Long? = null): List<FileItemDto>

    @GET("api/files/folders")
    suspend fun listFolders(): List<FileItemDto>

    /**
     * Photo grid source (AGENTS.md §5.2): the caller's own image files,
     * newest first, paginated. The end of the list is signalled by a short
     * page (`data.size < size`); there is no total count.
     */
    @GET("api/files/photos")
    suspend fun getPhotos(
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 50,
    ): List<FileItemDto>

    @POST("api/files")
    suspend fun createFolder(
        @Query("name") name: String,
        @Query("parentId") parentId: Long?,
    ): FileItemDto

    /** Multipart part name must be exactly "file" (AGENTS.md §5.2). */
    @Multipart
    @POST("api/files/upload")
    suspend fun uploadFile(
        @Part file: MultipartBody.Part,
        @Query("parentId") parentId: Long?,
    ): FileItemDto

    @GET("api/files/{id}/download")
    suspend fun downloadFile(@Path("id") id: Long): Response<ResponseBody>

    @GET("api/files/{id}/preview")
    suspend fun previewFile(@Path("id") id: Long): Response<ResponseBody>

    @PUT("api/files/{id}")
    suspend fun renameFile(@Path("id") id: Long, @Body request: RenameRequest): FileItemDto

    @DELETE("api/files/{id}")
    suspend fun deleteFile(@Path("id") id: Long): MessageResponse

    // --- Search ---

    @GET("api/search")
    suspend fun search(
        @Query("q") q: String,
        @Query("ownerId") ownerId: Long? = null,
    ): List<FileItemDto>
}