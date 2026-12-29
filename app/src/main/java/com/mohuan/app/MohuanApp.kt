package com.mohuan.app

import android.app.Application
import com.mohuan.app.data.local.AppDatabase
import com.mohuan.app.util.CrashLogger

class MohuanApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }

    override fun onCreate() {
        super.onCreate()
        // 全局崩溃日志：未捕获异常落盘到 filesDir/last_crash.txt，下次启动可读取，方便定位闪退
        CrashLogger.install(this)
    }
}
