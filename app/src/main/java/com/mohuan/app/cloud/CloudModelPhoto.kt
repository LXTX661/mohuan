package com.mohuan.app.cloud

import java.io.File

/**
 * 模特底图的云端存储：把用户上传的「模特全身照」存到云存储，
 * 换手机 / 重装 App 后登录同一账号即可自动恢复（不用每次重新上传）。
 *
 * 存储路径：runtime/users/{uid}/model/model.jpg（覆盖写入，永远只保留最新一张）
 * 复用同一套 CloudClient 的 storage 上传/下载能力。
 */
class CloudModelPhoto(private val client: CloudClient) {

    /** 模特底图的云端存储 Key */
    private fun modelKey(): String {
        val uid = client.userId ?: return "users/model/model.jpg"
        return "users/$uid/model/model.jpg"
    }

    /**
     * 上传模特底图到云端（覆盖旧图）。成功返回 true。
     * 未登录或图片不存在直接返回 false。
     */
    suspend fun upload(localPath: String): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val file = File(localPath)
        if (!file.exists()) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (bytes.isEmpty()) return false
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + modelKey()
        // 云存储上传接口带 x-upsert: true → 覆盖同名对象
        val resp = client.postRaw(path, "image/jpeg", bytes)
        return resp.isSuccess
    }

    /**
     * 从云端下载模特底图到本地文件 [dstFile]（覆盖）。成功返回 true。
     * 云端没有这张图时返回 false。
     */
    suspend fun download(dstFile: File): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val key = "runtime/" + modelKey()
        val bytes = client.getBytes(CloudConfig.STORAGE_PATH + "/object/" + key, withAuth = true)
            ?: return false
        if (bytes.isEmpty()) return false
        return try {
            dstFile.parentFile?.mkdirs()
            dstFile.writeBytes(bytes)
            true
        } catch (e: Exception) {
            false
        }
    }
}
