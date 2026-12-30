package com.mohuan.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import coil.compose.AsyncImage
import com.mohuan.app.data.*
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import kotlinx.coroutines.launch

/**
 * 衣物详情页：照片可全屏查看、放大缩小、左右翻页浏览；支持编辑（可取消/确认）
 * 需求4
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ClothingDetailScreen(
    vm: MainViewModel,
    items: List<ClothingItem>,
    initialIndex: Int,
    onBack: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var currentIndex by remember { mutableStateOf(initialIndex) }

    if (editing) {
        val item = items.getOrNull(currentIndex)
        if (item != null) {
            EditClothingScreen(
                vm = vm,
                item = item,
                onCancel = { editing = false },
                onDone = { editing = false }
            )
            return
        }
    }

    // 查看模式：全屏照片 + 翻页
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        pageCount = { items.size }
    )
    LaunchedEffect(pagerState.currentPage) {
        currentIndex = pagerState.currentPage
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            ZoomableImage(items[page].photoPath)
        }

        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = androidx.compose.ui.graphics.Color.White)
            }
            Text(
                "${currentIndex + 1} / ${items.size}",
                color = androidx.compose.ui.graphics.Color.White,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            IconButton(onClick = { editing = true }) {
                Icon(Icons.Filled.Edit, contentDescription = "编辑", tint = androidx.compose.ui.graphics.Color.White)
            }
        }

        // 底部信息栏
        val cur = items.getOrNull(currentIndex)
        if (cur != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(cur.category, color = androidx.compose.ui.graphics.Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    listOf(cur.season, cur.color, cur.thickness).filter { it.isNotBlank() }.joinToString(" · "),
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
                if (cur.styleTags.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        cur.styleTags.split(",").joinToString(" · ") { it.trim() },
                        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                }
                if (cur.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "备注：${cur.note}",
                        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/** 可双指缩放、拖动的图片组件 */
@Composable
private fun ZoomableImage(path: String) {
    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    if (scale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = path,
            contentDescription = "衣物照片",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        )
    }
}

/**
 * 衣物编辑界面：可修改各项内容，可取消或确认保存
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditClothingScreen(
    vm: MainViewModel,
    item: ClothingItem,
    onCancel: () -> Unit,
    onDone: () -> Unit
) {
    var category by remember { mutableStateOf(item.category) }
    var selectedSeasons by remember {
        mutableStateOf(parseSeasonSet(item.season))
    }
    var subtype by remember { mutableStateOf(item.subtype) }
    var color by remember { mutableStateOf(item.color) }
    var thickness by remember { mutableStateOf(item.thickness) }
    var isWarm by remember { mutableStateOf(item.isWarm) }
    var isWaterproof by remember { mutableStateOf(item.isWaterproof) }
    var excluded by remember { mutableStateOf(item.excluded) }
    var priceText by remember { mutableStateOf(if (item.price > 0) item.price.toInt().toString() else "") }
    var note by remember { mutableStateOf(item.note) }
    var selectedStyles by remember { mutableStateOf(item.styleTags.split(",").filter { it.isNotBlank() }.toSet()) }

    // 照片替换状态（AI 美化换图）
    var currentPhoto by remember { mutableStateOf(item.photoPath) }
    var photoChanged by remember { mutableStateOf(false) }
    var generatingImages by remember { mutableStateOf(false) }
    var generatedImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var showImagePicker by remember { mutableStateOf(false) }
    var genMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // AI 智能识别状态（识别照片 → 自动回填类别/细分/颜色/厚度/季节/风格）
    var recognizing by remember { mutableStateOf(false) }
    var recognizeMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("编辑衣物", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "取消")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            vm.updateItem(
                                item.copy(
                                    photoPath = currentPhoto,
                                    category = category,
                                    season = buildSeasonString(selectedSeasons),
                                    subtype = subtype,
                                    color = color,
                                    thickness = thickness,
                                    isWarm = isWarm,
                                    isWaterproof = isWaterproof,
                                    styleTags = selectedStyles.joinToString(","),
                                    note = note,
                                    excluded = excluded
                                ),
                                withPhoto = photoChanged
                            )
                            onDone()
                        }
                    ) { Text("确认", color = AccentTerracotta, fontWeight = FontWeight.Bold) }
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
            // 照片预览（小图）+ AI 美化换图；点照片可打开全屏大图并缩放
            var showFullPhoto by remember { mutableStateOf(false) }
            if (showFullPhoto) {
                FullScreenImageViewer(path = currentPhoto, onDismiss = { showFullPhoto = false })
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clickable { showFullPhoto = true }
            ) {
                AsyncImage(
                    model = currentPhoto,
                    contentDescription = "衣物照片（点击查看大图）",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(WarmBeige, RoundedCornerShape(16.dp))
                )
                // 右下角「放大查看」提示角标
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("点图看大图", color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp)
                }
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        generatingImages = true
                        genMessage = null
                        // 美化前先做一次图片识别，拿到「照片里真实是什么品类」再美化，
                        // 避免按错存的类别（如把鞋存成了上装）去美化 → 结果变成一件上衣
                        val rec = vm.recognizeClothing(currentPhoto)
                        if (rec != null) {
                            category = rec.category
                            subtype = rec.subtype
                            color = rec.color
                            thickness = rec.thickness
                            isWarm = rec.isWarm
                            if (rec.seasons.isNotEmpty()) selectedSeasons = rec.seasons.toSet()
                            if (rec.styleTags.isNotEmpty()) selectedStyles = rec.styleTags.toSet()
                        }
                        val result = vm.generateClothingImages(currentPhoto, category, color, 3, subtype, thickness)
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

            // AI 智能识别：识别当前照片 → 自动回填类别/细分/颜色/厚度/季节/风格
            Button(
                onClick = {
                    scope.launch {
                        recognizing = true
                        recognizeMessage = null
                        val result = vm.recognizeClothing(currentPhoto)
                        recognizing = false
                        if (result != null) {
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
                            recognizeMessage = "识别完成，已自动填入，可手动调整后保存"
                        } else {
                            recognizeMessage = "识别失败，请手动填写（或检查网络后重试）"
                        }
                    }
                },
                enabled = !recognizing,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (recognizing) "AI 识别中…" else "AI 智能识别（自动填写下方信息）",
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

            LabeledChips("类别", ClothingCategory.entries.map { it.label }, category, 3) {
                category = it
                subtype = "" // 切换类别时清空细分类型
            }
            MultiLabeledChips(
                "细分类型",
                ClothingSubtype.byCategoryLabel(category).map { it.label },
                if (subtype.isBlank()) emptySet() else setOf(subtype),
                4,
                singleSelect = true
            ) { selected -> subtype = selected.firstOrNull() ?: "" }
            MultiLabeledChips(
                "季节（可多选）",
                Season.entries.map { it.label },
                selectedSeasons,
                3
            ) { selected -> selectedSeasons = selected }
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

            // 暂不推荐（歇一歇）：勾选后穿搭推荐/出行规划暂时跳过这件衣物，衣橱里仍保留
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = excluded, onCheckedChange = { excluded = it })
                Text("暂不推荐（歇一歇）", fontWeight = FontWeight.Medium)
            }
            Text(
                "勾选后，穿搭推荐和出行规划会暂时跳过这件衣物（衣橱里仍保留，取消勾选即恢复推荐）",
                fontSize = 11.sp,
                color = TextSecondary,
                lineHeight = 16.sp
            )

            // 价格（用于计算单次穿着成本 cost-per-wear；可不填）
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("价格（元）", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { v -> priceText = v.filter { it.isDigit() || it == '.' } },
                    singleLine = true,
                    placeholder = { Text("可不填，用于算单次成本") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                "填了价格后，会在闲置率统计里计算「单次穿着成本 ＝ 价格 ÷ 穿着次数」",
                fontSize = 11.sp,
                color = TextSecondary,
                lineHeight = 16.sp
            )

            // 风格标签
            Column {
                Text("风格（可多选）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                StylePresets.STYLE_PRESETS.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { style ->
                            val isSelected = style in selectedStyles
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(
                                        if (isSelected) AccentTerracotta else WarmCard,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        selectedStyles =
                                            if (isSelected) selectedStyles - style else selectedStyles + style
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

            // 备注
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            // 底部按钮：取消 / 确认
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("取消") }
                Button(
                    onClick = {
                        vm.updateItem(
                            item.copy(
                                photoPath = currentPhoto,
                                category = category,
                                season = buildSeasonString(selectedSeasons),
                                subtype = subtype,
                                color = color,
                                thickness = thickness,
                                isWarm = isWarm,
                                isWaterproof = isWaterproof,
                                styleTags = selectedStyles.joinToString(","),
                                note = note,
                                excluded = excluded,
                                price = priceText.toDoubleOrNull() ?: 0.0
                            ),
                            withPhoto = photoChanged
                        )
                        onDone()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text("确认保存", fontWeight = FontWeight.Bold) }
            }

            Spacer(Modifier.height(24.dp))
        }

        // AI 美化换图选图弹窗
        if (showImagePicker) {
            ImagePickerDialog(
                originalPath = currentPhoto,
                generatedPaths = generatedImages,
                onPick = { picked ->
                    if (picked != null) {
                        currentPhoto = picked
                        photoChanged = true
                    }
                    showImagePicker = false
                }
            )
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
 * 多选标签组件（季节多选 / 细分类型单选）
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

/** 把存储的季节字符串解析为标签集合（兼容单值/多值/旧数据） */
private fun parseSeasonSet(seasonField: String): Set<String> {
    if (seasonField.isBlank()) return setOf(Season.ALL_SEASON.label)
    val labels = seasonField.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }
    return if (labels.isEmpty()) setOf(Season.ALL_SEASON.label) else labels.toSet()
}

/** 把季节多选集合归一化为存储字符串 */
private fun buildSeasonString(selected: Set<String>): String {
    val order = listOf(Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER)
    val concrete = order.map { it.label }.filter { it in selected }
    if (concrete.isEmpty()) return Season.ALL_SEASON.label
    return concrete.joinToString(",")
}
