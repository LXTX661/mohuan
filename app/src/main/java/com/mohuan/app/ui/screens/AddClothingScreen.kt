package com.mohuan.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var selectedSeasons by remember { mutableStateOf(setOf(Season.ALL_SEASON.label)) }
    var subtype by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(ClothingColor.UNKNOWN.label) }
    var thickness by remember { mutableStateOf("适中") }
    var isWarm by remember { mutableStateOf(false) }
    var isWaterproof by remember { mutableStateOf(false) }
    var excluded by remember { mutableStateOf(false) }
    var priceText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var selectedStyles by remember { mutableStateOf(setOf<String>()) }
    var showCamera by remember { mutableStateOf(false) }

    // AI 识别状态
    var recognizing by remember { mutableStateOf(false) }
    var recognizeMessage by remember { mutableStateOf<String?>(null) }
    // 是否已识别过/手动改过类别：false 时类别是默认「上装」，美化前需先识别一次拿到真实品类
    var recognized by remember { mutableStateOf(false) }

    // AI 美化换图状态
    var generatingImages by remember { mutableStateOf(false) }
    var generatedImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var showImagePicker by remember { mutableStateOf(false) }
    var genMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 相册选图
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoPath = PhotoStore.saveImage(context, uri)
        }
    }

    // 如果正在拍照，显示 CameraX 界面
    if (showCamera) {
        CameraCaptureScreen(
            onPhotoTaken = { path ->
                showCamera = false
                photoPath = path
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

            // AI 识别按钮（拍照/选图后可用）
            if (photoPath != null) {
                Button(
                    onClick = {
                        val path = photoPath ?: return@Button
                        scope.launch {
                            recognizing = true
                            recognizeMessage = null
                            val result = vm.recognizeClothing(path)
                            recognizing = false
                            if (result != null) {
                                // 自动填入识别结果
                                category = result.category
                                subtype = result.subtype
                                color = result.color
                                thickness = result.thickness
                                isWarm = result.isWarm
                                if (result.seasons.isNotEmpty()) {
                                    selectedSeasons = result.seasons.toSet()
                                }
                                if (result.styleTags.isNotEmpty()) {
                                    selectedStyles = result.styleTags.toSet()
                                }
                                recognized = true
                                recognizeMessage = "识别完成，已自动填入，可手动调整后保存"
                            } else {
                                recognizeMessage = "识别失败，请手动填写（或检查网络后重试）"
                            }
                        }
                    },
                    enabled = !recognizing,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (recognizing) "AI 识别中…" else "AI 智能识别",
                        fontWeight = FontWeight.Bold
                    )
                }
                recognizeMessage?.let { msg ->
                    Text(
                        msg,
                        fontSize = 13.sp,
                        color = if (msg.startsWith("识别完成")) AccentSage else TextSecondary
                    )
                }

                // AI 美化换图按钮：拍照不好看时，生成更好看的同款图供选择
                OutlinedButton(
                    onClick = {
                        val path = photoPath ?: return@OutlinedButton
                        scope.launch {
                            generatingImages = true
                            genMessage = null
                            // 美化前先做一次图片识别，拿到「照片里真实是什么品类」再美化，
                            // 避免按错存的类别（如把鞋存成了上装）去美化 → 结果变成一件上衣
                            genMessage = "先识别一下是什么衣物…"
                            val rec = vm.recognizeClothing(path)
                            if (rec != null) {
                                category = rec.category
                                subtype = rec.subtype
                                color = rec.color
                                thickness = rec.thickness
                                isWarm = rec.isWarm
                                if (rec.seasons.isNotEmpty()) selectedSeasons = rec.seasons.toSet()
                                if (rec.styleTags.isNotEmpty()) selectedStyles = rec.styleTags.toSet()
                                recognized = true
                                recognizeMessage = "识别完成，已自动填入，可手动调整后保存"
                            }
                            genMessage = null
                            val result = vm.generateClothingImages(path, category, color, 3, subtype, thickness)
                            generatingImages = false
                            if (result.images.isNotEmpty()) {
                                generatedImages = result.images
                                showImagePicker = true
                            } else {
                                genMessage = result.error ?: "生成失败，请稍后重试"
                            }
                        }
                    },
                    enabled = !generatingImages,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (generatingImages) "AI 美化生成中…" else "AI 美化换图（生成更好看的同款）",
                        fontWeight = FontWeight.Bold
                    )
                }
                genMessage?.let { msg ->
                    Text(msg, fontSize = 13.sp, color = TextSecondary)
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

            // 分类标签
            LabeledChips("类别", ClothingCategory.entries.map { it.label }, category, 3) {
                category = it
                subtype = "" // 切换类别时清空细分类型，避免残留不匹配的值
                recognized = true // 用户已手动指定类别，美化时不再自动覆盖
            }

            // 细分类型（随类别联动）
            MultiLabeledChips(
                "细分类型",
                ClothingSubtype.byCategoryLabel(category).map { it.label },
                if (subtype.isBlank()) emptySet() else setOf(subtype),
                4,
                singleSelect = true
            ) { selected ->
                subtype = selected.firstOrNull() ?: ""
            }

            // 季节（多选）
            MultiLabeledChips(
                "季节（可多选）",
                Season.entries.map { it.label },
                selectedSeasons,
                3
            ) { selected ->
                selectedSeasons = selected
            }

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

            // 暂不推荐（歇一歇）：勾选后穿搭推荐不会搭配这件衣物，衣橱里仍保留
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = excluded, onCheckedChange = { excluded = it })
                Text("暂不推荐（歇一歇）", fontWeight = FontWeight.Medium)
            }
            Text(
                "勾选后，穿搭推荐和出行规划会暂时跳过这件衣物（衣橱里仍保留，可随时在编辑里恢复）",
                fontSize = 11.sp,
                color = TextSecondary,
                lineHeight = 16.sp
            )

            // 价格（用于计算单次穿着成本；可不填）
            OutlinedTextField(
                value = priceText,
                onValueChange = { v -> priceText = v.filter { it.isDigit() || it == '.' } },
                label = { Text("价格（元，可不填）") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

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
                    // 季节多选：为空或仅"四季通用"时归一化为"四季通用"，否则按选中顺序拼接
                    val seasonStr = buildSeasonString(selectedSeasons)
                    vm.addItem(
                        ClothingItem(
                            photoPath = path,
                            category = category,
                            season = seasonStr,
                            subtype = subtype,
                            color = color,
                            thickness = thickness,
                            isWarm = isWarm,
                            isWaterproof = isWaterproof,
                            styleTags = selectedStyles.joinToString(","),
                            note = note,
                            aiRecognized = false,
                            excluded = excluded,
                            price = priceText.toDoubleOrNull() ?: 0.0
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

        // AI 美化换图选图弹窗：展示原图 + 生成的候选图，用户点选其一
        if (showImagePicker) {
            ImagePickerDialog(
                originalPath = photoPath,
                generatedPaths = generatedImages,
                onPick = { picked ->
                    if (picked != null) {
                        photoPath = picked
                    }
                    showImagePicker = false
                }
            )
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
    val styles = StylePresets.STYLE_PRESETS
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

/**
 * 多选标签组件：可勾选多个（如季节多选），或单选（singleSelect=true）。
 */
@Composable
private fun MultiLabeledChips(
    label: String,
    options: List<String>,
    selected: Set<String>,
    chunk: Int,
    singleSelect: Boolean = false,
    onSelect: (Set<String>) -> Unit
) {
    Column {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        options.chunked(chunk).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { opt ->
                    val isSelected = opt in selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                if (isSelected) AccentTerracotta else WarmCard,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                val next = if (singleSelect) {
                                    if (isSelected) emptySet() else setOf(opt)
                                } else {
                                    if (isSelected) selected - opt else selected + opt
                                }
                                onSelect(next)
                            }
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

/**
 * 把季节多选集合归一化为存储字符串：
 * - 空 / 只含「四季通用」→ "四季通用"
 * - 含「四季通用」且有其它季节 → 去掉「四季通用」只保留具体季节（四季通用等价于全部）
 * - 否则按固定顺序（春夏秋冬）拼接
 */
private fun buildSeasonString(selected: Set<String>): String {
    val order = listOf(Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER)
    val concrete = order.map { it.label }.filter { it in selected }
    if (concrete.isEmpty()) return Season.ALL_SEASON.label
    return concrete.joinToString(",")
}

/**
 * 「AI 美化换图」选图弹窗：左侧展示原图，右侧横向滑动展示生成的候选图。
 * 用户点选任意一张即采用；点「换一批」重新生成；点「取消」保持原图。
 *
 * @param originalPath   原图（用户自拍）
 * @param generatedPaths AI 生成的候选图列表
 * @param onPick         选中结果回调（null 表示取消，保持原图）
 * @param onRefresh      可选：点「换一批」时触发重新生成
 */
@Composable
fun ImagePickerDialog(
    originalPath: String?,
    generatedPaths: List<String>,
    onPick: (String?) -> Unit,
    onRefresh: (() -> Unit)? = null
) {
    // 点缩略图先打开大图预览（可放大缩小），在预览里点「采用这张」才真正选用
    var previewPath by remember { mutableStateOf<String?>(null) }
    var previewLabel by remember { mutableStateOf("") }

    // 大图预览层：盖在选图弹窗之上
    previewPath?.let { p ->
        FullScreenImageViewer(
            path = p,
            onDismiss = { previewPath = null },
            footer = {
                Button(
                    onClick = {
                        previewPath = null
                        onPick(p)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("采用这张（${previewLabel}）", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = { onPick(null) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择图片", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                if (onRefresh != null) {
                    TextButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "换一批", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("换一批", color = AccentTerracotta, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        text = {
            Column {
                Text("点图片看大图预览（可放大缩小），预览里点「采用这张」才选用", fontSize = 12.sp, color = TextSecondary)
                Spacer(Modifier.height(12.dp))

                // 横向滑动：原图 + 生成图
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 原图
                    originalPath?.let { path ->
                        item(key = "original") {
                            PickableImage(path, label = "原图", onClick = {
                                previewPath = path
                                previewLabel = "原图"
                            })
                        }
                    }
                    // 生成图
                    items(generatedPaths.size, key = { "gen_$it" }) { i ->
                        PickableImage(generatedPaths[i], label = "AI ${i + 1}", onClick = {
                            previewPath = generatedPaths[i]
                            previewLabel = "AI ${i + 1}"
                        })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(null) }) {
                Text("取消", color = TextSecondary)
            }
        },
        containerColor = WarmCard,
        shape = RoundedCornerShape(16.dp)
    )
}

/** 选图弹窗里的单张可点选图片卡片（点击看大图预览） */
@Composable
private fun PickableImage(path: String, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = path,
            contentDescription = label,
            modifier = Modifier
                .size(120.dp)
                .background(WarmBeige, RoundedCornerShape(12.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.sp, color = TextSecondary)
    }
}
