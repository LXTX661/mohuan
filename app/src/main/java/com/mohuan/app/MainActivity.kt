package com.mohuan.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mohuan.app.ui.MohuanApp
import com.mohuan.app.ui.theme.AccentTerracotta
import com.mohuan.app.ui.theme.MohuanTheme
import com.mohuan.app.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    // 需要申请的运行时权限（相册用系统 Photo Picker，免权限，故不申请存储权限）
    private val requiredPermissions = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.CAMERA
    )

    private var showPermissionGuide by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        // 权限结果返回后，无论是否全部授权都进入主界面（未授权的功能会再次按需申请）
        showPermissionGuide = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MohuanTheme {
                val needPermission = remember { hasMissingPermission() }
                LaunchedEffect(Unit) {
                    if (needPermission) {
                        showPermissionGuide = true
                    }
                }
                if (showPermissionGuide) {
                    PermissionGuideScreen(
                        onGrant = {
                            permissionLauncher.launch(requiredPermissions.toTypedArray())
                        }
                    )
                } else {
                    MohuanApp()
                }
            }
        }
    }

    private fun hasMissingPermission(): Boolean {
        return requiredPermissions.any {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
    }
}

@Composable
private fun PermissionGuideScreen(onGrant: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "开启权限，让魔换更好用",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "为了正常使用以下功能，需要你授权：\n\n" +
                "📍 定位 —— 获取实时天气，为你推荐穿搭\n" +
                "📷 相机 —— 拍照录入你的衣物\n" +
                "🖼️ 相册 —— 从相册选择衣物照片\n\n" +
                "这些权限仅用于上述功能，不会用于其他用途。",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = onGrant,
            colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("去授权", fontWeight = FontWeight.Bold)
        }
    }
}
