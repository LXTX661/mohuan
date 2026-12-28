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

    /** 模特底图的云端存储 Key */
    private fun modelKey(): String {
        val uid = client.userId ?: return "users/wardrobe/model_photo.jpg"
        return "users/$uid/wardrobe/model_photo.jpg"
    }

    /**
     * 上传模特底图到云端（覆盖旧图）。成功返回 null，失败返回**真实错误信息**（便于界面展示）。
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
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + modelKey()
        // 云存储上传接口带 x-upsert: true → 覆盖同名对象
        val resp = client.postRaw(path, contentTypeOf(file.name), bytes)
        if (!resp.isSuccess) {
            // 真实错误（HTTP code + 服务端 message）
            val body = resp.body ?: ""
            val msg = runCatching {
                org.json.JSONObject(body).optString("message", "").ifBlank { body }
            }.getOrDefault(body)
            return "HTTP ${resp.code}：${msg.take(150)}"
        }
        // 上传成功后再确认一次：GET 能取到才算真的成功（防止「返回 2xx 但对象不落在预期路径」）
        val key = "runtime/" + modelKey()
        val check = client.getBytes(CloudConfig.STORAGE_PATH + "/object/" + key, withAuth = true)
        if (check == null || check.isEmpty()) {
            return "上传后校验失败：云端取不到这张图（路径 $key）"
        }
        return null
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
     * 兼容旧路径：先取新路径 users/{uid}/wardrobe/model_photo.jpg，取不到再试旧的 users/{uid}/model/model.jpg。
     */
    suspend fun download(dstFile: File): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val candidates = mutableListOf("runtime/" + modelKey())
        val uid = client.userId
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
