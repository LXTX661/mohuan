package com.mohuan.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.mohuan.app.ui.MohuanApp
import com.mohuan.app.ui.theme.MohuanTheme
import com.mohuan.app.MohuanApp as AppHolder

class MainActivity : ComponentActivity() {

    // 定位权限（天气/穿搭推荐需要）
    private val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private var pendingAfterPermission: (() -> Unit)? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        if (granted) {
            pendingAfterPermission?.invoke()
        }
        pendingAfterPermission = null
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingAfterPermission?.invoke()
        }
        pendingAfterPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MohuanTheme {
                MohuanApp(
                    onRequestLocation = { afterGrant ->
                        if (hasLocationPermission()) {
                            afterGrant()
                        } else {
                            pendingAfterPermission = afterGrant
                            locationPermissionLauncher.launch(locationPermissions)
                        }
                    },
                    onRequestCamera = { afterGrant ->
                        if (hasCameraPermission()) {
                            afterGrant()
                        } else {
                            pendingAfterPermission = afterGrant
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                )
            }
        }
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
}
