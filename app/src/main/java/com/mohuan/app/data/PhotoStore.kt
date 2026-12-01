package com.mohuan.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 照片本地存储：将选中的图片复制到应用私有目录，避免相册图片被删导致失效
 */
object PhotoStore {

    fun saveImage(context: Context, uri: Uri): String {
        val dir = File(context.filesDir, "wardrobe_photos")
        if (!dir.exists()) dir.mkdirs()
        val name = "IMG_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        val target = File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target.absolutePath
    }

    /**
     * 把已有文件复制到衣橱私有目录（用于 CameraX 拍照后保存）
     */
    fun saveFile(context: Context, sourceFile: File): String {
        val dir = File(context.filesDir, "wardrobe_photos")
        if (!dir.exists()) dir.mkdirs()
        val name = "IMG_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        val target = File(dir, name)
        sourceFile.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    fun deleteImage(path: String) {
        if (path.isBlank()) return
        runCatching { File(path).delete() }
    }

    fun listAll(context: Context): List<String> {
        val dir = File(context.filesDir, "wardrobe_photos")
        return if (dir.exists()) dir.listFiles()?.map { it.absolutePath } ?: emptyList()
        else emptyList()
    }
}
