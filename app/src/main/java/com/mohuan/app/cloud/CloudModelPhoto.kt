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
     * 上传模特底图到云端（覆盖旧图）。成功返回 true。
     * 未登录或图片不存在直接返回 false。
     * 注意：这里**上传原图不压缩**（原图更清晰，试穿生成效果更好）。
     */
    suspend fun upload(localPath: String): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val file = File(localPath)
        if (!file.exists()) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (bytes.isEmpty()) return false
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + modelKey()
        // 云存储上传接口带 x-upsert: true → 覆盖同名对象
        val resp = client.postRaw(path, contentTypeOf(file.name), bytes)
        return resp.isSuccess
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
