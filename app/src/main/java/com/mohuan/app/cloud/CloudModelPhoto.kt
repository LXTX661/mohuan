package com.mohuan.app.cloud

import java.io.File

/**
 * 模特底图的云端存储：把用户上传的「模特全身照」存到云存储，
 * 换手机 / 重装 App 后登录同一账号即可自动恢复（不用每次重新上传）。
 *
 * 存储路径：`runtime/users/{uid}/wardrobe/model_photo.jpg`（覆盖写入，永远只保留最新一张）。
 *
 * ⚠️ 为什么放 wardrobe 目录而不是单独建 model 目录：
 * 衣物照片上传走 `users/{uid}/wardrobe/` 是已验证可用的路径；
 * 云存储对目录前缀可能有白名单限制，单独建 `model` 目录会「上传失败」（v2.31.0 实测）。
 * 这里复用同一已验证前缀，文件名用 model_photo.jpg 区分。
 */
class CloudModelPhoto(private val client: CloudClient) {

    /**
     * 模特底图的云端存储 Key。
     *
     * ⚠️ 云服务（CloudBase 存储）不支持覆盖同名对象：对已存在的 Key 再次上传会返回
     * HTTP 409 STORAGE_KEY_ALREADY_EXISTS（实测 x-upsert: true 无效）。
     * 因此每次上传使用新的文件名 model_photo_{时间戳}.jpg，上传成功后再删除旧版本。
     */
    private fun modelPrefix(): String {
        val uid = client.userId ?: return "users/wardrobe"
        return "users/$uid/wardrobe"
    }

    /** 云存储对文件名只接受有限字符，中文等统一替换为下划线 */
    private fun safeName(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    /**
     * 上传模特底图到云端。成功返回 null，失败返回**真实错误信息**（便于界面展示）。
     * 每次用新文件名上传（避免 409 已存在），成功后再尽力清理旧文件。
     *
     * @param localPath 本地图片路径
     * @return null 表示成功；非空字符串为失败原因（含 HTTP code / 服务端消息）
     */
    suspend fun upload(localPath: String): String? {
        if (client.accessToken.isNullOrBlank()) return "未登录（token 为空）"
        val file = File(localPath)
        if (!file.exists()) return "本地图片不存在"
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return "读取本地图片失败"
        if (bytes.isEmpty()) return "本地图片为空"
        val ext = file.name.substringAfterLast('.', "jpg").lowercase().let { e ->
            if (e in listOf("jpg", "jpeg", "png", "webp", "gif")) e else "jpg"
        }
        val prefix = modelPrefix()
        val newName = "model_photo_${System.currentTimeMillis()}.$ext"
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + prefix + "/" + newName
        val resp = client.postRaw(path, contentTypeOf(newName), bytes)
        if (!resp.isSuccess) {
            // 真实错误（HTTP code + 服务端 message）
            val body = resp.body ?: ""
            val msg = runCatching {
                org.json.JSONObject(body).optString("message", "").ifBlank { body }
            }.getOrDefault(body)
            return "HTTP ${resp.code}：${msg.take(150)}"
        }
        // 上传成功后再确认一次：GET 能取到才算真的成功（防止「返回 2xx 但对象不落在预期路径」）
        val key = "runtime/$prefix/$newName"
        val check = client.getBytes(CloudConfig.STORAGE_PATH + "/object/" + key, withAuth = true)
        if (check == null || check.isEmpty()) {
            return "上传后校验失败：云端取不到这张图（路径 $key）"
        }
        // 尽力清理旧版本模特底图（失败不影响本次上传）
        runCatching {
            val uid = client.userId
            if (uid != null) {
                // 只删真实列出的文件（listOldModelPhotos 末尾补的兼容路径不参与删除）
                listOldModelPhotos(uid, includeLegacy = false).filter { it != key }.forEach { oldKey ->
                    client.delete(CloudConfig.STORAGE_PATH + "/object/" + oldKey, withAuth = true)
                }
            }
        }
        return null
    }

    /** 列出该用户 wardrobe 目录下所有模特底图 Key（runtime/users/{uid}/wardrobe/model_photo*） */
    private suspend fun listOldModelPhotos(uid: String, includeLegacy: Boolean = true): List<String> {
        if (uid.isBlank()) return emptyList()
        val resp = client.post(
            CloudConfig.STORAGE_PATH + "/object/list/runtime",
            org.json.JSONObject().apply {
                put("prefix", "$uid/wardrobe")
                put("limit", 1000)
                put("offset", 0)
            }
        )
        val json = resp.json() ?: return emptyList()
        val arr: org.json.JSONArray = json.optJSONArray("objects")
            ?: (if (json.has("0") || json.length() > 0 && json.optJSONObject("name") == null) org.json.JSONArray(resp.body ?: "[]") else return emptyList())
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name", "") ?: ""
            if (name.startsWith("model_photo")) result.add("runtime/users/$uid/wardrobe/$name")
        }
        // 兼容旧的固定文件名（仅下载探测时使用，不参与删除）
        if (includeLegacy && result.isEmpty()) result.add("runtime/users/$uid/wardrobe/model_photo.jpg")
        return result
    }

    /** 按扩展名给 content-type（png 等原图保持原格式） */
    private fun contentTypeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
    }

    /**
     * 从云端下载模特底图到本地文件 [dstFile]（覆盖）。成功返回 true。
     * 云端没有这张图时返回 false。
     * 依次尝试：目录里最新的 model_photo_* 文件 → 旧的固定路径 wardrobe/model_photo.jpg → 更早的 model/model.jpg。
     */
    suspend fun download(dstFile: File): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val candidates = mutableListOf<String>()
        val uid = client.userId
        val prefix = modelPrefix()
        // 新的带时间戳的文件名：取时间戳最大的（最新上传的）
        val listed = runCatching { listOldModelPhotos(uid ?: "") }.getOrDefault(emptyList())
            .filter { it.contains("/wardrobe/model_photo_") }
            .sortedByDescending { it.substringAfterLast('/') }
        // 只在有带时间戳的新文件时用它；否则回落到旧固定路径
        if (listed.isNotEmpty()) candidates.addAll(listed)
        // 旧的固定文件名（v2.31.x 上传成功的）
        if (uid != null) candidates.add("runtime/users/$uid/wardrobe/model_photo.jpg")
        candidates.add("runtime/$prefix/model_photo.jpg")
        if (uid != null) candidates.add("runtime/users/$uid/model/model.jpg")
        for (key in candidates) {
            val bytes = client.getBytes(CloudConfig.STORAGE_PATH + "/object/" + key, withAuth = true)
                ?: continue
            if (bytes.isEmpty()) continue
            try {
                dstFile.parentFile?.mkdirs()
                dstFile.writeBytes(bytes)
                return true
            } catch (e: Exception) {
                continue
            }
        }
        return false
    }
}
