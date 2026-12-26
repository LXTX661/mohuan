package com.mohuan.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.mohuan.app.data.PhotoStore
import java.io.File
import java.util.concurrent.Executors

/**
 * App 内置相机取景界面（CameraX）
 * 解决 Android 14 系统相机权限降级导致的"仅可访问拍摄的照片"问题，
 * 在 App 内直接取景拍照，不依赖系统相机 App。
 */
@Composable
fun CameraCaptureScreen(onPhotoTaken: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            CameraXPreview(onPhotoTaken = onPhotoTaken)
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("需要相机权限才能拍照", color = Color.White)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("授权相机")
                }
            }
        }

        // 顶部返回
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
        }
    }
}

@Composable
private fun CameraXPreview(onPhotoTaken: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }

    // 取景器
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PreviewView(ctx).apply {
                // FIT_CENTER：取景画面完整显示（不裁剪放大），保证取景与最终成片大小/构图一致
                scaleType = PreviewView.ScaleType.FIT_CENTER
            }.also { previewView = it }
        }
    )

    // 响应 lensFacing 变化重新绑定相机（修复切换前后摄像头无反应）
    LaunchedEffect(lensFacing, previewView) {
        val pv = previewView ?: return@LaunchedEffect
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val cameraProvider = cameraProviderFuture.get()
        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(pv.surfaceProvider)
        }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        imageCapture = capture

        try {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                preview,
                capture
            )
        } catch (e: Exception) {
            // 绑定失败忽略
        }
    }

    // 底部控制栏
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 48.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        // 切换前后摄像头
        IconButton(
            onClick = {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                    CameraSelector.LENS_FACING_FRONT
                else
                    CameraSelector.LENS_FACING_BACK
            }
        ) {
            Icon(
                Icons.Filled.Cameraswitch,
                contentDescription = "切换摄像头",
                tint = Color.White,
                modifier = Modifier.size(32.dp)
            )
        }

        // 快门（外圈 + 内圈）
        Box(
            modifier = Modifier
                .size(76.dp)
                .background(Color.White.copy(alpha = 0.3f), CircleShape)
                .clickable {
                    val capture = imageCapture ?: return@clickable
                    val file = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
                    // 记录本次拍摄所用摄像头，用于拍完后决定是否镜像校正
                    val isFront = lensFacing == CameraSelector.LENS_FACING_FRONT
                    val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
                    capture.takePicture(
                        outputOptions,
                        executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                // 校正方向：前置摄像头做镜像 + 按 EXIF/传感器旋转修正，避免左旋 90 度
                                normalizePhoto(file, isFront)
                                val savedPath = PhotoStore.saveFile(context, file)
                                onPhotoTaken(savedPath)
                            }

                            override fun onError(exception: ImageCaptureException) {
                                // 拍照失败，静默返回
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(Color.White, CircleShape)
            )
        }

        // 占位保持对称
        Spacer(Modifier.size(48.dp))
    }
}

/**
 * 校正照片方向与镜像，避免前置摄像头拍出的图左旋 90 度或左右颠倒。
 *
 * 处理逻辑：
 * 1. 用 ExifInterface 读取 JPEG 的 EXIF 方向角（前置摄像头传感器常带 90/270 度旋转）。
 * 2. 根据方向角用 Matrix 旋转，把像素摆正。
 * 3. 若为前置摄像头，再做水平镜像，取消自动镜像效果。
 * 4. 写回同一文件，并清除 EXIF 方向标记（避免后续查看器再次旋转）。
 */
private fun normalizePhoto(file: File, isFront: Boolean) {
    try {
        // 读取 EXIF 方向角
        var rotation = 0
        runCatching {
            val exif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
            )) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> rotation = 90
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> rotation = 180
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> rotation = 270
            }
        }

        val opts = android.graphics.BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val src = android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts) ?: return

        val matrix = android.graphics.Matrix()
        // 按 EXIF 方向旋转摆正
        if (rotation != 0) {
            matrix.postRotate(rotation.toFloat())
        }
        // 前置摄像头再做水平镜像
        if (isFront) {
            matrix.postScale(-1f, 1f)
        }

        val corrected = if (matrix.isIdentity) src else
            android.graphics.Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)

        file.outputStream().use { out ->
            corrected.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
        }

        // 写回后清除 EXIF 方向标记，防止后续查看器按旧方向再转一次
        runCatching {
            val exif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            exif.setAttribute(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL.toString()
            )
            exif.saveAttributes()
        }

        if (corrected !== src) src.recycle()
        if (corrected !== src) corrected.recycle()
    } catch (e: Exception) {
        // 校正失败则保留原图
    }
}
