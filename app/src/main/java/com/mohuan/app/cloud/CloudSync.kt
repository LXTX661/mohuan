package com.mohuan.app.cloud

import android.content.Context
import android.content.SharedPreferences
import com.mohuan.app.data.ClothingItem

/**
 * 云同步管理器：负责登录状态持久化 + 衣物数据的云端同步编排。
 *
 * - 登录后 token 存 SharedPreferences，卸载重装后同一账号自动恢复
 * - 新增/编辑/删除衣物时同步到云端
 * - 登录后首次从云端拉取合并到本地
 */
class CloudSync(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("mohuan_cloud", Context.MODE_PRIVATE)

    val client = CloudClient()
    val auth = CloudAuth(client)
    val wardrobe = CloudWardrobe(client)

    /** 模特底图云端存储（换手机/重装后登录同一账号可自动恢复） */
    val modelPhoto = CloudModelPhoto(client)

    /** 用户附加数据：穿着记录（闲置率）/计划购买清单/出行计划 */
    val userData = CloudUserData(client)

    /** 是否已登录（有 token） */
    val isLoggedIn: Boolean
        get() = client.accessToken != null

    /** 已登录手机号 */
    val loggedPhone: String
        get() = prefs.getString("phone", "") ?: ""

    /** 启动时恢复已保存的登录状态 */
    fun restoreSession() {
        val token = prefs.getString("access_token", null)
        if (!token.isNullOrBlank()) {
            client.accessToken = token
            // 优先用已保存的 user_id；若为空（旧版本未正确保存），从 token JWT 的 sub 兜底解析
            var uid = prefs.getString("user_id", null)
            if (uid.isNullOrBlank()) {
                uid = parseUidFromToken(token)
                if (!uid.isNullOrBlank()) {
                    prefs.edit().putString("user_id", uid).apply()
                }
            }
            client.userId = uid
        }
    }

    /**
     * 真实校验当前登录状态：向云端发一个带鉴权的轻量请求，
     * 根据返回码判断 access token 是否仍然有效（未过期/未失效）。
     *
     * 仅本地存有 token 不足以判断「已登录」，token 可能已过期或被撤销，
     * 因此登录按钮的绿色/灰色状态必须基于本方法的真实验证结果。
     */
    suspend fun verifySession(): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        return try {
            val resp = client.get(CloudConfig.DB_PATH + "/clothing_items?select=id&limit=1", withAuth = true)
            // 200 表示鉴权通过；401/403 表示 token 失效
            resp.isSuccess
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 从 access_token（JWT）的 payload 里解析 sub 字段作为 uid 兜底。
     * token 形如 header.payload.signature，payload 是 base64url 编码的 JSON，其中 sub 即用户 id。
     */
    private fun parseUidFromToken(token: String): String? {
        return runCatching {
            val parts = token.split('.')
            if (parts.size < 2) return null
            val payload = parts[1]
            val json = String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP))
            val obj = org.json.JSONObject(json)
            obj.optString("sub", "").ifBlank { null }
        }.getOrNull()
    }

    fun saveSession(phone: String) {
        prefs.edit()
            .putString("access_token", client.accessToken)
            .putString("user_id", client.userId)
            .putString("phone", phone)
            .apply()
    }

    fun clearSession() {
        prefs.edit().clear().apply()
        client.accessToken = null
        client.userId = null
    }

    /** 发送验证码 */
    suspend fun sendOtp(phone: String): String? = auth.sendOtp(phone)

    /** 校验验证码并登录 */
    suspend fun login(phone: String, verificationId: String, code: String): Boolean {
        val token = auth.verifyAndSignIn(phone, verificationId, code)
        if (token != null) {
            saveSession(phone)
            return true
        }
        return false
    }

    /** 退出登录 */
    suspend fun logout() {
        auth.signOut()
        clearSession()
    }

    // ============ 衣物同步 ============

    /** 上传照片并新增云端记录，返回云端 id */
    suspend fun pushNewItem(item: ClothingItem): Long? {
        if (!isLoggedIn) return null
        // 1. 上传照片
        val fileName = item.photoPath.substringAfterLast('/').ifBlank { "photo.jpg" }
        val photoUrl = wardrobe.uploadPhoto(item.photoPath, fileName) ?: ""
        // 2. 新增记录
        val cloudItem = CloudWardrobe.CloudItem(
            id = 0,
            category = item.category,
            season = item.season,
            color = item.color,
            thickness = item.thickness,
            isWarm = item.isWarm,
            isWaterproof = item.isWaterproof,
            styleTags = item.styleTags,
            note = item.note,
            photoUrl = photoUrl,
            subtype = item.subtype
        )
        return wardrobe.insert(cloudItem)
    }

    /** 更新云端记录（照片可选重传：withPhoto=true 时重新上传本地照片并回写 photo_url） */
    suspend fun pushUpdateItem(item: ClothingItem, withPhoto: Boolean = false): Boolean {
        if (!isLoggedIn || item.cloudId <= 0) return false
        var photoUrl = ""
        if (withPhoto && item.photoPath.isNotBlank()) {
            val fileName = item.photoPath.substringAfterLast('/').ifBlank { "photo.jpg" }
            photoUrl = wardrobe.uploadPhoto(item.photoPath, fileName) ?: ""
        }
        val cloudItem = CloudWardrobe.CloudItem(
            id = item.cloudId,
            category = item.category,
            season = item.season,
            color = item.color,
            thickness = item.thickness,
            isWarm = item.isWarm,
            isWaterproof = item.isWaterproof,
            styleTags = item.styleTags,
            note = item.note,
            photoUrl = photoUrl,
            subtype = item.subtype
        )
        return wardrobe.update(item.cloudId, cloudItem)
    }

    /** 删除云端记录 */
    suspend fun pushDeleteItem(cloudId: Long): Boolean {
        if (!isLoggedIn || cloudId <= 0) return false
        return wardrobe.delete(cloudId)
    }

    /** 拉取云端所有衣物 */
    suspend fun pullAll(): List<CloudWardrobe.CloudItem> {
        if (!isLoggedIn) return emptyList()
        return wardrobe.fetchAll()
    }
}
