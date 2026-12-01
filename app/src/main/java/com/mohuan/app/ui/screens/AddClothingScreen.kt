package com.mohuan.app.ui.screens

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mohuan.app.data.*
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import com.mohuan.app.vision.CloudVisionRecognizer
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddClothingScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current

    var photoPath by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf(ClothingCategory.TOP.label) }
    var season by remember { mutableStateOf(Season.ALL_SEASON.label) }
    var color by remember { mutableStateOf(ClothingColor.UNKNOWN.label) }
    var thickness by remember { mutableStateOf("适中") }
    var isWarm by remember { mutableStateOf(false) }
    var isWaterproof by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var styleTags by remember { mutableStateOf("") }
    var aiRecognized by remember { mutableStateOf(false) }
    var showCameraError by remember { mutableStateOf<String?>(null) }
    var recognizing by remember { mutableStateOf(false) }
    var recognitionHint by remember { mutableStateOf<String?>(null) }

    // 识别器（云端 GLM-4V-Flash / Qwen-VL，未配 Key 时自动跳过）
    val recognizer = remember { CloudVisionRecognizer() }
    val scope = rememberCoroutineScope()

    // 触发识别
    fun runRecognition(path: String) {
        scope.launch {
            recognizing = true
            recognitionHint = "AI 正在识别衣物，请稍候…"
            val result = recognizer.recognize(path)
            recognizing = false
            if (result != null) {
                category = result.category.label
                season = result.season.label
                color = result.color.label
                thickness = result.thickness
                isWarm = result.isWarm
                isWaterproof = result.isWaterproof
                aiRecognized = true
                recognitionHint = "已自动识别：${result.category.label} · ${result.color.label} · ${result.season.label}（可手动修改）"
            } else {
                recognitionHint = "识别未成功，请手动选择分类（可检查网络后重试）"
            }
        }
    }

    // 临时拍照文件
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // 相册选图
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoPath = PhotoStore.saveImage(context, uri)
            photoPath?.let { runRecognition(it) }
        }
    }

    // 拍照
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && pendingCameraUri != null) {
            photoPath = PhotoStore.saveImage(context, pendingCameraUri!!)
            photoPath?.let { runRecognition(it) }
        } else if (!success) {
            showCameraError = "拍照失败，请改用相册选择"
        }
    }

    // 权限
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createCameraUri(context)?.also { pendingCameraUri = it }
            if (uri != null) takePictureLauncher.launch(uri) else showCameraError = "无法创建拍照文件"
        } else {
            showCameraError = "未授予相机权限，请改用相册选择"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("添加衣物", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmBeige)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 照片区域
            if (photoPath != null) {
                AsyncImage(
                    model = photoPath,
                    contentDescription = "衣物照片",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(WarmBeige, RoundedCornerShape(16.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(WarmBeige, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("拍照或从相册选择衣物照片", color = TextSecondary)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("拍照")
                }
                Button(
                    onClick = {
                        pickImageLauncher.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("相册")
                }
            }

            showCameraError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            // AI 识别状态提示
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (aiRecognized) AccentSage.copy(alpha = 0.15f) else AccentSage.copy(alpha = 0.10f)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (recognizing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = AccentSage
                        )
                    } else {
                        Icon(
                            if (aiRecognized) Icons.Filled.CheckCircle else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = AccentSage,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        recognitionHint
                            ?: "拍照/选图后 AI 会自动识别类别、颜色、季节。识别有误可手动修改。",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }

            // 类别
            Text("类别", fontWeight = FontWeight.Bold)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ClothingCategory.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            FilterChip(
                                selected = category == c.label,
                                onClick = { category = c.label },
                                label = { Text(c.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            // 季节
            Text("季节", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Season.entries.forEach { s ->
                    FilterChip(
                        selected = season == s.label,
                        onClick = { season = s.label },
                        label = { Text(s.label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 颜色
            Text("颜色", fontWeight = FontWeight.Bold)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ClothingColor.entries.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            FilterChip(
                                selected = color == c.label,
                                onClick = { color = c.label },
                                label = { Text(c.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            // 厚度
            Text("厚度", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("薄", "适中", "厚").forEach { t ->
                    FilterChip(
                        selected = thickness == t,
                        onClick = { thickness = t },
                        label = { Text(t) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 属性开关
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isWarm, onCheckedChange = { isWarm = it })
                    Text("保暖")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isWaterproof, onCheckedChange = { isWaterproof = it })
                    Text("防水")
                }
            }

            // 风格标签
            OutlinedTextField(
                value = styleTags,
                onValueChange = { styleTags = it },
                label = { Text("风格标签（逗号分隔，如 休闲,正式）") },
                modifier = Modifier.fillMaxWidth()
            )

            // 备注
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                modifier = Modifier.fillMaxWidth()
            )

            // 保存
            Button(
                onClick = {
                    val path = photoPath ?: return@Button
                    vm.addItem(
                        ClothingItem(
                            photoPath = path,
                            category = category,
                            season = season,
                            color = color,
                            thickness = thickness,
                            isWarm = isWarm,
                            isWaterproof = isWaterproof,
                            styleTags = styleTags,
                            note = note,
                            aiRecognized = aiRecognized
                        )
                    ) { onBack() }
                },
                enabled = photoPath != null,
                colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("保存到衣橱", fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun createCameraUri(context: android.content.Context): Uri? {
    val dir = File(context.filesDir, "camera_temp")
    if (!dir.exists()) dir.mkdirs()
    val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
