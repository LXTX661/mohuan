package com.mohuan.app.cloud

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 云端衣物仓库：对接云数据库 clothing_items 表（PostgREST）+ 照片存储（Supabase Storage）。
 *
 * 数据模型（对应云端表 clothing_items）：
 * id, owner_id(自动 auth.uid()), category, season, color, thickness,
 * is_warm, is_waterproof, style_tags, note, photo_url, created_at
 */
class CloudWardrobe(private val client: CloudClient) {

    data class CloudItem(
        val id: Long,
        val category: String,
        val season: String,
        val color: String,
        val thickness: String,
        val isWarm: Boolean,
        val isWaterproof: Boolean,
        val styleTags: String,
        val note: String,
        val photoUrl: String,
        val createdAt: Long = 0
    )

    /** 照片存储路径前缀：users/{uid}/wardrobe/ */
    private fun photoPrefix(): String {
        val uid = client.userId ?: return "users/wardrobe"
        return "users/$uid/wardrobe"
    }

    /**
     * 上传照片到云存储，返回公开可访问的 URL（失败返回 null）
     */
    suspend fun uploadPhoto(localPath: String, fileName: String): String? {
        val file = File(localPath)
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val ext = fileName.substringAfterLast('.', "jpg").ifBlank { "jpg" }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val path = CloudConfig.STORAGE_PATH + "/objects/" + photoPrefix() + "/" + safeName
        val contentType = when (ext.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        val resp = client.postRaw(path, contentType, bytes)
        if (!resp.isSuccess) return null

        // Supabase Storage 上传成功返回 Key 或 Id，公开 URL 拼法：{endpoint}/storage/v1/object/public/{bucket}/{path}
        // workbuddy 云服务封装后，尝试从响应取 url，否则用返回的 key 拼
        val json = resp.json()
        val returnedKey = json?.optString("Key", "")
            ?.ifBlank { json?.optString("key", "") }
        val returnedUrl = json?.optString("url", "")
        if (returnedUrl.isNotBlank()) return returnedUrl
        if (returnedKey.isNotBlank()) return returnedKey

        // 兜底：返回相对路径 key
        return "$photoPrefix()/$safeName"
    }

    /**
     * 查询当前用户的所有衣物
     */
    suspend fun fetchAll(): List<CloudItem> {
        val resp = client.get(
            CloudConfig.DB_PATH + "/clothing_items?select=*&order=created_at.desc"
        )
        if (!resp.isSuccess) return emptyList()
        val arr = resp.json()?.optJSONArray("items")
            ?: runCatching { JSONArray(resp.body ?: "[]") }.getOrNull()
            ?: JSONArray()
        val list = mutableListOf<CloudItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                CloudItem(
                    id = o.optLong("id"),
                    category = o.optString("category"),
                    season = o.optString("season"),
                    color = o.optString("color", "未识别"),
                    thickness = o.optString("thickness", "适中"),
                    isWarm = o.optBoolean("is_warm", false),
                    isWaterproof = o.optBoolean("is_waterproof", false),
                    styleTags = o.optString("style_tags", ""),
                    note = o.optString("note", ""),
                    photoUrl = o.optString("photo_url", ""),
                    createdAt = o.optLong("created_at", 0)
                )
            )
        }
        return list
    }

    /**
     * 新增一条衣物记录，返回云端 id（失败返回 null）
     */
    suspend fun insert(item: CloudItem): Long? {
        val body = JSONObject().apply {
            put("category", item.category)
            put("season", item.season)
            put("color", item.color)
            put("thickness", item.thickness)
            put("is_warm", item.isWarm)
            put("is_waterproof", item.isWaterproof)
            put("style_tags", item.styleTags)
            put("note", item.note)
            put("photo_url", item.photoUrl)
        }
        val resp = client.post(CloudConfig.DB_PATH + "/clothing_items?select=*", body)
        if (!resp.isSuccess) return null
        val json = resp.json() ?: return null
        // PostgREST 带 ?select=* 且 header Prefer:return=representation 时返回新行；否则返回空
        val id = json.optLong("id", 0)
        if (id > 0) return id
        // 尝试数组形式
        val arr = json.optJSONArray("items")
        val firstId = arr?.optJSONObject(0)?.optLong("id", 0) ?: 0
        return if (firstId > 0) firstId else null
    }

    /**
     * 更新一条衣物记录（按云端 id）
     */
    suspend fun update(id: Long, item: CloudItem): Boolean {
        val body = JSONObject().apply {
            put("category", item.category)
            put("season", item.season)
            put("color", item.color)
            put("thickness", item.thickness)
            put("is_warm", item.isWarm)
            put("is_waterproof", item.isWaterproof)
            put("style_tags", item.styleTags)
            put("note", item.note)
            if (item.photoUrl.isNotBlank()) put("photo_url", item.photoUrl)
        }
        val resp = client.patch(CloudConfig.DB_PATH + "/clothing_items?id=eq.$id", body)
        return resp.isSuccess
    }

    /**
     * 删除一条衣物记录（按云端 id）
     */
    suspend fun delete(id: Long): Boolean {
        val resp = client.delete(CloudConfig.DB_PATH + "/clothing_items?id=eq.$id")
        return resp.isSuccess
    }
}
