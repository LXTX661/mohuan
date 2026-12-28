package com.mohuan.app.ai

import android.content.Context
import java.io.File

/**
 * 模特底图存储：保存用户上传的「模特全身照」（试穿用）。
 *
 * - 图片保存在应用私有目录 filesDir/model_photos/model.jpg
 * - 同时用 SharedPreferences 记住路径，便于快速读取
 * - 用户可随时替换（重新选一张全身照）
 * - 记录「是否已上传云端 / 是否有本地未上传的修改」（云同步用）
 */
object ModelPhotoStore {

    private const val PREF_NAME = "mohuan_model"
    private const val KEY_PATH = "model_photo_path"
    private const val KEY_CLOUD_SYNCED = "model_photo_cloud_synced"
    private const val KEY_UPLOAD_ORIGINAL = "model_photo_upload_original"

    /** 是否「上传原图」：默认 true → 传原图（更清晰）；false → 压缩后上传（省流量） */
    fun isUploadOriginal(context: Context): Boolean =
        prefs(context).getBoolean(KEY_UPLOAD_ORIGINAL, true)

    fun setUploadOriginal(context: Context, original: Boolean) {
        prefs(context).edit().putBoolean(KEY_UPLOAD_ORIGINAL, original).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun dir(context: Context): File =
        File(context.filesDir, "model_photos").also { it.mkdirs() }

    /** 当前模特底图路径；未设置返回 null */
    fun getPath(context: Context): String? {
        val p = prefs(context).getString(KEY_PATH, null) ?: return null
        return if (File(p).exists()) p else null
    }

    fun hasModel(context: Context): Boolean = getPath(context) != null

    /** 当前底图是否已同步到云端（上次上传成功） */
    fun isCloudSynced(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLOUD_SYNCED, false)

    /** 重置云端同步标记（换了新图 / 上传成功后调用） */
    fun setCloudSynced(context: Context, synced: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLOUD_SYNCED, synced).apply()
    }

    /** 本地底图文件（下载覆盖时用） */
    fun localFile(context: Context): File = File(dir(context), "model.jpg")

    /** 把用户选的图片复制为模特底图，返回新路径 */
    fun save(context: Context, srcPath: String): String? {
        return try {
            val src = File(srcPath)
            if (!src.exists()) return null
            val dst = File(dir(context), "model.jpg")
            src.copyTo(dst, overwrite = true)
            prefs(context).edit().putString(KEY_PATH, dst.absolutePath)
                .putBoolean(KEY_CLOUD_SYNCED, false)  // 换了新图 → 标记待上传云端
                .apply()
            dst.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** 把用户从相册选中的 Uri 保存为模特底图（直接按 Uri 读流写入，不经衣橱目录） */
    fun saveFromUri(context: Context, uri: android.net.Uri): String? {
        return try {
            val dst = File(dir(context), "model.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            prefs(context).edit().putString(KEY_PATH, dst.absolutePath)
                .putBoolean(KEY_CLOUD_SYNCED, false)  // 换了新图 → 标记待上传云端
                .apply()
            dst.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** 从云端下载的字节写入本地并标记已同步 */
    fun saveFromBytes(context: Context, bytes: ByteArray): String? {
        return try {
            val dst = File(dir(context), "model.jpg")
            dst.writeBytes(bytes)
            prefs(context).edit().putString(KEY_PATH, dst.absolutePath)
                .putBoolean(KEY_CLOUD_SYNCED, true)
                .apply()
            dst.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** 清除模特底图 */
    fun clear(context: Context) {
        File(dir(context), "model.jpg").delete()
        prefs(context).edit().remove(KEY_PATH).putBoolean(KEY_CLOUD_SYNCED, false).apply()
    }
}
