package com.mohuan.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.*
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import com.mohuan.app.vision.CloudVisionRecognizer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddClothingScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onRequestCamera: (afterGrant: () -> Unit) -> Unit
) {
    val context = LocalContext.current

    var photoPath by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf(ClothingCategory.TOP.label) }
    var season by remember { mutableStateOf(Season.ALL_SEASON.label) }
    var color by remember { mutableStateOf(ClothingColor.UNKNOWN.label) }
    var thickness by remember { mutableStateOf("适中") }
    var isWarm by remember { mutableStateOf(false) }
    var isWaterproof by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var selectedStyles by remember { mutableStateOf(setOf<String>()) }
    var aiRecognized by remember { mutableStateOf(false) }
    var recognizing by remember { mutableStateOf(false) }
    var recognitionHint by remember { mutableStateOf<String?>(null) }
    var showCamera by remember { mutableStateOf(false) }

    val recognizer = remember { CloudVisionRecognizer() }
    val scope = rememberCoroutineScope()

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
                if (result.styleTags.isNotEmpty()) selectedStyles = result.styleTags.toSet()
                aiRecognized = true
                val styleText = if (result.styleTags.isNotEmpty()) " · ${result.styleTags.joinToString("/")}" else ""
                recognitionHint = "已自动识别：${result.category.label} · ${result.color.label} · ${result.season.label}$styleText"
            } else {
                recognitionHint = "识别未成功，请手动选择（可检查网络）"
            }
        }
    }

    // 相册选图
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoPath = PhotoStore.saveImage(context, uri)
            photoPath?.let { runRecognition(it) }
        }
    }

    // 如果正在拍照，显示 CameraX 界面
    if (showCamera) {
        CameraCaptureScreen(
            onPhotoTaken = { path ->
                showCamera = false
                photoPath = path
                runRecognition(path)
            },
            onBack = { showCamera = false }
        )
        return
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
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 照片区域
            if (photoPath != null) {
                AsyncImage(
                    model = photoPath,
                    contentDescription = "衣物照片",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .background(WarmBeige, RoundedCornerShape(20.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .background(WarmBeige, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("拍照或从相册选择衣物照片", color = TextSecondary)
                    }
                }
            }

            // 拍照/相册按钮
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        onRequestCamera { showCamera = true }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("拍照", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("相册", fontWeight = FontWeight.Bold)
                }
            }

            // AI 识别状态
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (aiRecognized) SuccessGreen.copy(alpha = 0.1f) else AccentSage.copy(alpha = 0.1f)
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (recognizing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                    } else {
                        Icon(
                            if (aiRecognized) Icons.Filled.CheckCircle else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (aiRecognized) SuccessGreen else AccentSage,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        recognitionHint ?: "拍照/选图后 AI 自动识别类别、颜色、季节",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }

            // 分类标签
            LabeledChips("类别", ClothingCategory.entries.map { it.label }, category, 3) { category = it }
            LabeledChips("季节", Season.entries.map { it.label }, season, 3) { season = it }
            LabeledChips("颜色", ClothingColor.entries.map { it.label }, color, 4) { color = it }
            LabeledChips("厚度", listOf("薄", "适中", "厚", "加厚"), thickness, 4) { thickness = it }

            // 属性开关
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isWarm, onCheckedChange = { isWarm = it })
                    Text("保暖")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isWaterproof, onCheckedChange = { isWaterproof = it })
                    Text("防水")
                }
            }

            // 风格标签（预设多选）
            StyleTagsSelector(selectedStyles) { selectedStyles = it }

            // 备注
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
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
                            styleTags = selectedStyles.joinToString(","),
                            note = note,
                            aiRecognized = aiRecognized
                        )
                    ) { onBack() }
                },
                enabled = photoPath != null,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("保存到衣橱", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 风格标签多选组件：预设风格词表，可多选、可手动取消
 */
@Composable
private fun StyleTagsSelector(
    selected: Set<String>,
    onSelect: (Set<String>) -> Unit
) {
    val styles = CloudVisionRecognizer.STYLE_PRESETS
    Column {
        Text("风格（可多选）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        // 用 FlowRow 式布局：手动分行（每行 5 个）
        styles.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { style ->
                    val isSelected = style in selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                if (isSelected) AccentTerracotta else WarmCard,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                onSelect(
                                    if (isSelected) selected - style else selected + style
                                )
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            style,
                            color = if (isSelected) androidx.compose.ui.graphics.Color.White else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun LabeledChips(
    label: String,
    options: List<String>,
    selected: String,
    chunk: Int,
    onSelect: (String) -> Unit
) {
    Column {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        options.chunked(chunk).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { opt ->
                    val isSelected = selected == opt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                if (isSelected) AccentTerracotta else WarmCard,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(opt) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            opt,
                            color = if (isSelected) androidx.compose.ui.graphics.Color.White else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                repeat(chunk - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
