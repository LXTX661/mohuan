package com.mohuan.app

import android.app.Application
import com.mohuan.app.data.local.AppDatabase

class MohuanApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
}
