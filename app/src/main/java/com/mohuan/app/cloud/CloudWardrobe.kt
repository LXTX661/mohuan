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
        val subtype: String = "",
        val createdAt: Long = 0
    )

    /** 照片存储路径前缀：users/{uid}/wardrobe/ */
    private fun photoPrefix(): String {
        val uid = client.userId ?: return "users/wardrobe"
        return "users/$uid/wardrobe"
    }

    /**
     * 上传照片到云存储，返回存储对象 Key（失败返回 null）。
     *
     * 实测确认的正确端点（WorkBuddy 云服务 / CloudBase 兼容存储）：
     * POST /.cloud/storage/object/runtime/users/{uid}/wardrobe/{fileName}
     *   - 逻辑 bucket 固定为 "runtime"，路径必须带 runtime 前缀
     *   - header：x-upsert: true、content-type、cache-control
     *   - 返回 {"Id":"...","Key":"runtime/users/{uid}/wardrobe/xxx.jpg"}
     * 返回的 Key 可直接作为下载路径（GET /.cloud/storage/object/{Key}）。
     */
    suspend fun uploadPhoto(localPath: String, fileName: String): String? {
        val file = File(localPath)
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val ext = fileName.substringAfterLast('.', "jpg").ifBlank { "jpg" }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        // 正确路径：object/runtime/users/{uid}/wardrobe/{safeName}
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + photoPrefix() + "/" + safeName
        val contentType = when (ext.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        val resp = client.postRaw(path, contentType, bytes)
        if (!resp.isSuccess) return null

        // 上传成功返回 {"Id":"...","Key":"runtime/users/{uid}/wardrobe/xxx.jpg"}
        val json = resp.json()
        val returnedKey = json?.optString("Key", "")
            ?.ifBlank { json?.optString("key", "") ?: "" }
        if (!returnedKey.isNullOrBlank()) return returnedKey

        // 兜底：按已知结构拼接 Key（runtime/users/{uid}/wardrobe/{safeName}）
        return "runtime/${photoPrefix()}/$safeName"
    }

    /**
     * 下载照片字节。photoUrl 是上传时返回的存储 Key（形如 runtime/users/{uid}/wardrobe/xxx.jpg）。
     *
     * 实测确认的正确端点：
     * GET /.cloud/storage/object/{photoUrl}，带 Authorization 头，直接返回文件字节。
     * 失败返回 null。
     */
    suspend fun downloadPhoto(photoUrl: String): ByteArray? {
        if (photoUrl.isBlank()) return null
        // photoUrl 可能是完整 Key（含 runtime/ 前缀），也可能是旧的相对路径，做兼容处理
        val key = when {
            photoUrl.startsWith("runtime/") -> photoUrl
            else -> "runtime/$photoUrl"
        }
        return client.getBytes(CloudConfig.STORAGE_PATH + "/object/" + key, withAuth = true)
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
                    subtype = o.optString("subtype", ""),
                    createdAt = o.optLong("created_at", 0)
                )
            )
        }
        return list
    }

    /**
     * 新增一条衣物记录，返回云端 id（失败返回 null）
     *
     * 实测确认：必须带 Prefer: return=representation 头，服务端才会返回新插入的行；
     * 返回格式为顶层 JSON 数组 [{"id":40, ...}]（而非对象或 items 包裹）。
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
            put("subtype", item.subtype)
        }
        val resp = client.postWithHeaders(
            CloudConfig.DB_PATH + "/clothing_items?select=*",
            body,
            mapOf("Prefer" to "return=representation")
        )
        if (!resp.isSuccess) return null

        // 返回格式实测为顶层数组 [{"id":40, ...}]，优先解析数组
        val arr = runCatching { JSONArray(resp.body ?: "") }.getOrNull()
        if (arr != null && arr.length() > 0) {
            val firstId = arr.optJSONObject(0)?.optLong("id", 0) ?: 0
            if (firstId > 0) return firstId
        }
        // 兼容对象形式
        val json = resp.json()
        val id = json?.optLong("id", 0) ?: 0
        if (id > 0) return id
        // 兼容 items 包裹形式
        val itemsArr = json?.optJSONArray("items")
        val itemsFirstId = itemsArr?.optJSONObject(0)?.optLong("id", 0) ?: 0
        return if (itemsFirstId > 0) itemsFirstId else null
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
            put("subtype", item.subtype)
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
