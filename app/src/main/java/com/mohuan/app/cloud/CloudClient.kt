package com.mohuan.app.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 云端 HTTP 客户端：用 OkHttp 直接对接 WorkBuddy 云服务的 REST 接口（Supabase 兼容）。
 *
 * 鉴权机制（已确认）：
 * - 每个请求带 header：x-wb-webapp-access-key: <publishableKey>
 * - 登录后带 header：Authorization: Bearer <accessToken>
 *
 * 端点前缀：
 * - auth:     /.cloud/auth        (GoTrue 兼容)
 * - database: /.cloud/database/rest (PostgREST)
 * - storage:  /.cloud/storage     (Supabase Storage)
 */
class CloudClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json".toMediaType()

    /** 当前会话的 access token（登录后写入） */
    @Volatile
    var accessToken: String? = null

    /** 当前登录用户 uid（登录后写入，用于拼照片存储路径） */
    @Volatile
    var userId: String? = null

    data class CloudResponse(val code: Int, val body: String?) {
        val isSuccess: Boolean get() = code in 200..299
        fun json(): JSONObject? = body?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private fun builder(path: String, withAuth: Boolean): Request.Builder =
        Request.Builder()
            .url(CloudConfig.ENDPOINT + path)
            .header("x-wb-webapp-access-key", CloudConfig.PUBLISHABLE_KEY)
            .apply {
                if (withAuth && accessToken != null) {
                    header("Authorization", "Bearer $accessToken")
                }
            }

    /** POST（JSON body） */
    suspend fun post(path: String, body: JSONObject, withAuth: Boolean = true): CloudResponse =
        withContext(Dispatchers.IO) {
            val req = builder(path, withAuth)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            execute(req)
        }

    /**
     * POST（JSON body），可附带额外请求头。
     * 用于 PostgREST insert 时带 Prefer: return=representation，让服务端返回新插入的行（含 id）。
     */
    suspend fun postWithHeaders(
        path: String,
        body: JSONObject,
        headers: Map<String, String>,
        withAuth: Boolean = true
    ): CloudResponse = withContext(Dispatchers.IO) {
        val req = builder(path, withAuth)
            .apply {
                headers.forEach { (k, v) -> header(k, v) }
            }
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        execute(req)
    }

    /** POST 原始 body（用于文件上传） */
    suspend fun postRaw(
        path: String,
        contentType: String,
        bodyBytes: ByteArray,
        withAuth: Boolean = true
    ): CloudResponse = withContext(Dispatchers.IO) {
        val req = builder(path, withAuth)
            .header("Content-Type", contentType)
            .header("x-upsert", "true")
            .post(bodyBytes.toRequestBody(contentType.toMediaType()))
            .build()
        execute(req)
    }

    /** PATCH（部分更新，PostgREST） */
    suspend fun patch(path: String, body: JSONObject, withAuth: Boolean = true): CloudResponse =
        withContext(Dispatchers.IO) {
            val req = builder(path, withAuth)
                .patch(body.toString().toRequestBody(jsonMediaType))
                .build()
            execute(req)
        }

    /** DELETE */
    suspend fun delete(path: String, withAuth: Boolean = true): CloudResponse =
        withContext(Dispatchers.IO) {
            val req = builder(path, withAuth)
                .delete()
                .build()
            execute(req)
        }

    /** GET */
    suspend fun get(path: String, withAuth: Boolean = true): CloudResponse =
        withContext(Dispatchers.IO) {
            val req = builder(path, withAuth).get().build()
            execute(req)
        }

    /** GET 原始字节（用于下载照片等二进制内容）。失败返回 null。 */
    suspend fun getBytes(path: String, withAuth: Boolean = true): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val req = builder(path, withAuth).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code != 200) return@withContext null
                    resp.body?.bytes()
                }
            } catch (e: Exception) {
                null
            }
        }

    private fun execute(req: Request): CloudResponse {
        return try {
            client.newCall(req).execute().use { resp ->
                CloudResponse(resp.code, resp.body?.string())
            }
        } catch (e: Exception) {
            CloudResponse(0, null)
        }
    }
}
