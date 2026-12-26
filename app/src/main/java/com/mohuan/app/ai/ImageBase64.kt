package com.mohuan.app.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 图片 → Base64 工具（给 AI 多模态识别用）。
 * 会把图片等比缩小到最长边 [maxDim]，并压成 JPEG，控制请求体大小与耗时。
 */
object ImageBase64 {

    /** 将本地图片文件压缩成 base64（纯编码，不含 data: 前缀）。失败返回 null */
    fun encode(path: String, maxDim: Int = 640, quality: Int = 80): String? {
        return try {
            val file = File(path)
            if (!file.exists()) return null
            // 先只解码边界，按需采样
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (w / sample > maxDim || h / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
            // 再精确缩放到 maxDim 范围内
            val bw = bmp.width; val bh = bmp.height
            val longest = maxOf(bw, bh)
            val finalBmp = if (longest > maxDim) {
                val ratio = maxDim.toFloat() / longest
                val nw = (bw * ratio).toInt().coerceAtLeast(1)
                val nh = (bh * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, nw, nh, true).also { if (it !== bmp) bmp.recycle() }
            } else bmp
            val out = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            finalBmp.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    /** JPEG MIME（压缩后一律 JPEG） */
    const val JPEG_MIME = "image/jpeg"
}
