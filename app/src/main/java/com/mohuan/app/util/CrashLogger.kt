package com.mohuan.app.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全局崩溃日志：未捕获异常落盘到 filesDir/last_crash.txt（最多保留最近 5 次），
 * 下次启动时由界面/日志读取，方便排查「启动闪退」这类问题。
 */
object CrashLogger {

    private const val FILE_NAME = "last_crash.txt"

    fun install(context: Context) {
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val file = File(appCtx.filesDir, FILE_NAME)
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val entry = "[$time] thread=${thread.name}\n${sw}\n--------------\n"
                val old = if (file.exists()) file.readText() else ""
                // 只保留最近 5 次
                val merged = (entry + old).let { text ->
                    val parts = text.split("--------------")
                    parts.take(5).joinToString("--------------") { it }
                }
                file.writeText(merged)
            } catch (_: Throwable) {
                // 写日志失败不影响系统默认处理
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 读取最近一次崩溃日志（没有则 null） */
    fun readLast(context: Context): String? {
        return try {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (!file.exists()) null else file.readText().trim().ifBlank { null }
        } catch (_: Throwable) {
            null
        }
    }

    /** 清空崩溃日志 */
    fun clear(context: Context) {
        runCatching { File(context.applicationContext.filesDir, FILE_NAME).delete() }
    }
}
