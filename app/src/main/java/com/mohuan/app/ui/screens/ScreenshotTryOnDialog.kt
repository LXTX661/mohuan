package com.mohuan.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.mohuan.app.ai.ScreenshotItem
import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.WishItem
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 截图试同款弹窗：
 * 1. 上传截图 → AI 识别图里的衣物（单件/一套）
 * 2. 选择试穿范围（整套 / 截图里的某件单品）、选择是否配合衣橱衣物
 * 3. 生成试穿图（消耗 1 次每日试穿额度）
 * 4. 试穿后：可把截图里的衣物加入「计划购买清单」（含备注 + 截图 + 试穿图）
 */
@Composable
fun ScreenshotTryOnDialog(
    vm: MainViewModel,
    wardrobe: List<ClothingItem>,
    onDismiss: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val items by vm.screenshotItems.collectAsState()
    val recognizing by vm.screenshotRecognizing.collectAsState()
    val error by vm.screenshotError.collectAsState()
    val tryOnGenerating by vm.screenshotTryOnGenerating.collectAsState()
    val tryOnResult by vm.screenshotTryOnResult.collectAsState()
    val tryOnError by vm.screenshotTryOnError.collectAsState()
    val tryOnRemaining by vm.tryOnRemaining.collectAsState()
    // 试穿后从衣橱挑出的推荐搭配（截图款 + 衣橱单品）
    val matchedOutfits by vm.screenshotMatchedOutfits.collectAsState()
    // 推荐搭配的「模特试穿」：按套（index）记录状态/结果/错误
    val shotMatchedBusyIndex by vm.shotMatchedBusyIndex.collectAsState()
    val shotMatchedResults by vm.shotMatchedResults.collectAsState()
    val shotMatchedErrors by vm.shotMatchedErrors.collectAsState()

    var picked by remember(items) { mutableStateOf<List<ScreenshotItem>>(emptyList()) }
    var lastWishKey by remember { mutableStateOf("") }
    var useWardrobe by remember { mutableStateOf(true) }
    var pickedWardrobeIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showWardrobePicker by remember { mutableStateOf(false) }
    var showWishForm by remember { mutableStateOf(false) }
    var wishNote by remember { mutableStateOf("") }
    var wishName by remember { mutableStateOf("") }
    var wishCategory by remember { mutableStateOf("") }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var showScreenshotPreviewInDialog by remember { mutableStateOf<String?>(null) }
    var showResult by remember { mutableStateOf(false) }

    // 弹窗打开后立即拉取相册（与「截图试同款」按钮合并，少一步操作）
    var autoPickDone by remember { mutableStateOf(false) }

    // 保存截图到本地并识别（保存后 vm 内部用路径裁剪单品）
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            picked = emptyList()
            showResult = false
            lastWishKey = ""
            vm.clearShotMatchedResultsForNewShot()
            vm.recognizeScreenshot(uri)
        }
    }

    // 弹窗打开后自动拉起相册选图（仅一次）：点「截图试同款」→ 自动弹相册，少一步
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!autoPickDone) {
            autoPickDone = true
            pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    previewPath?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { previewPath = null })
    }
    showScreenshotPreviewInDialog?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { showScreenshotPreviewInDialog = null })
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 10.dp),
            colors = CardDefaults.cardColors(containerColor = WarmBeige),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                // 标题栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("截图试同款", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                    Text("今日剩 $tryOnRemaining 次", fontSize = 11.sp, color = TextSecondary)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }
                HorizontalDivider(color = DividerColor, thickness = 0.5.dp)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // ===== 1. 上传截图 =====
                    OutlinedButton(
                        onClick = {
                            pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (items.isEmpty() && !recognizing) "选择手机截图（商品页 / 穿搭图）" else "换一张截图", fontSize = 13.sp)
                    }

                    if (recognizing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                            Spacer(Modifier.width(8.dp))
                            Text("AI 正在识别截图里的衣物…", fontSize = 12.sp, color = TextSecondary)
                        }
                    }
                    if (error != null) {
                        Text(error!!, fontSize = 12.sp, color = DangerRed)
                    }

                    // ===== 2. 识别结果（可多选）=====
                    if (items.isNotEmpty()) {
                        Text("识别到 ${items.size} 件衣物，点选要试穿的：", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                        // 快捷选择
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallChip("整套试穿", selected = picked.size == items.size && items.size > 1) { picked = items }
                            SmallChip("清除选择", selected = false) { picked = emptyList() }
                        }
                        items.forEach { it ->
                            val selected = picked.contains(it)
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        width = if (selected) 1.5.dp else 0.5.dp,
                                        color = if (selected) AccentTerracotta else DividerColor,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        picked = if (selected) picked - it else picked + it
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) AccentTerracotta.copy(alpha = 0.08f) else WarmCard
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (selected) AccentTerracotta else TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(it.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                                        Text(
                                            // 完整信息展示：类别 · 细分 · 颜色 · 厚薄 · 季节 · 风格（和衣橱「新增衣物」字段一致）
                                            listOf(
                                                it.category,
                                                it.subtype,
                                                it.color,
                                                it.thickness.takeIf { t -> t.isNotBlank() && t != "适中" } ?: "",
                                                if (it.seasons.isNotEmpty()) it.seasons.joinToString("/") else "",
                                                if (it.styleTags.isNotEmpty()) it.styleTags.take(2).joinToString("/") else ""
                                            ).filter { s -> s.isNotBlank() }.joinToString(" · "),
                                            fontSize = 11.sp, color = TextSecondary
                                        )
                                    }
                                    Text(it.positionLabel(), fontSize = 10.sp, color = TextSecondary)
                                }
                            }
                        }
                        // 试穿范围提示
                        if (picked.size > 1) {
                            Text(
                                "将把截图里的这 ${picked.size} 件作为「整套」穿到模特身上",
                                fontSize = 11.sp, color = AccentTerracotta
                            )
                        } else if (picked.size == 1) {
                            Text(
                                "只试穿截图里的「${picked.first().name}」，其余部位可以用衣橱里的衣物配合",
                                fontSize = 11.sp, color = AccentTerracotta
                            )
                        }
                    }

                    // ===== 3. 配合衣橱衣物：默认自动从衣橱挑最合适的补位（也可手动指定）=====
                    if (items.isNotEmpty() && wardrobe.isNotEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = AccentSage.copy(alpha = 0.10f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(
                                    "会用衣橱里的衣物自动补位：截图里已有的类别不重复，缺的（下装/外套/鞋子等）按当前天气从衣橱里挑最合适的搭配",
                                    fontSize = 11.sp,
                                    color = TextPrimary,
                                    lineHeight = 16.sp
                                )
                                // 自动挑好的衣橱单品（裤子/鞋子）展示：用户能看到系统配了什么，点一下可以换
                                if (useWardrobe && pickedWardrobeIds.isEmpty() && wardrobe.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    // 没手动点选时也预览自动搭配（取识别到的上装/第一件）→ 换一张不同上衣的截图能看到不同搭配
                                    val autoSel = picked.ifEmpty { listOfNotNull(items.firstOrNull { it.category == "上装" || it.category == "外套" } ?: items.firstOrNull()) }
                                    vm.autoCompanionsForScreenshot(autoSel).let { comps ->
                                        if (comps.isNotEmpty()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("将自动搭配：", fontSize = 11.sp, color = TextSecondary)
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    comps.take(4).forEach { w ->
                                                        Box(
                                                            modifier = Modifier
                                                                .size(34.dp)
                                                                .background(WarmCard, RoundedCornerShape(8.dp))
                                                        ) {
                                                            AsyncImage(
                                                                model = w.photoPath,
                                                                contentDescription = w.category,
                                                                contentScale = ContentScale.Crop,
                                                                modifier = Modifier.fillMaxSize()
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("手动指定衣橱衣物（可选，不选=自动挑）", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                                    Switch(checked = useWardrobe, onCheckedChange = { useWardrobe = it })
                                }
                                if (useWardrobe) {
                                    OutlinedButton(
                                        onClick = { showWardrobePicker = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            if (pickedWardrobeIds.isEmpty()) "选择衣橱衣物（不选=自动补位）" else "已选 ${pickedWardrobeIds.size} 件衣橱衣物",
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (pickedWardrobeIds.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            wardrobe.filter { it.id in pickedWardrobeIds }.take(4).forEach { w ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .background(WarmCard, RoundedCornerShape(10.dp))
                                                        .clickable { previewPath = w.photoPath }
                                                ) {
                                                    AsyncImage(
                                                        model = w.photoPath,
                                                        contentDescription = w.category,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ===== 4. 试穿按钮 / 结果 =====
                    if (items.isNotEmpty()) {
                        val canTry = picked.isNotEmpty() && !tryOnGenerating
                        Button(
                            onClick = {
                                val wardrobeSel = if (useWardrobe) wardrobe.filter { it.id in pickedWardrobeIds } else emptyList()
                                val tryMode = if (picked.size > 1) "整套" else picked.firstOrNull()?.name ?: "单品"
                                vm.tryOnScreenshot(picked, tryMode, wardrobeSel)
                            },
                            enabled = canTry,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            if (tryOnGenerating) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("正在生成试穿图…（约 30 秒）", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            } else {
                                Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("生成试穿图（今日剩 $tryOnRemaining 次）", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                        if (tryOnError != null && !tryOnGenerating) {
                            Text(tryOnError!!, fontSize = 12.sp, color = DangerRed)
                        }
                    }

                    // 试穿结果
                    if (tryOnResult != null) {
                        Text("✅ 试穿生成成功", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SuccessGreen)
                        AsyncImage(
                            model = tryOnResult,
                            contentDescription = "试穿图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp)
                                .background(WarmCard, RoundedCornerShape(14.dp))
                                .clickable { previewPath = tryOnResult }
                        )
                        Text("点图可放大查看", fontSize = 11.sp, color = TextSecondary)

                        // 试穿图下方：从衣橱里配出来的几套推荐搭配（截图款 + 衣橱单品）
                        if (matchedOutfits.isNotEmpty()) {
                            Text("👗 从你衣橱里挑出的搭配方案（截图款 + 衣橱单品）", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary)
                            matchedOutfits.forEachIndexed { idx, o ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .background(AccentTerracotta.copy(alpha = 0.12f), RoundedCornerShape(6.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("${idx + 1}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                o.name + (if (o.score > 0) " · 协调 ${o.score}" else ""),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            o.items.take(4).forEach { it ->
                                                val isShot = it.id < 0
                                                // 截图虚拟单品没有 photoPath → 用截图本身兜底显示
                                                val img = if (it.photoPath.isNotBlank()) it.photoPath else vm.screenshotPathSnapshot() ?: ""
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .aspectRatio(1f)
                                                            .background(WarmBeige, RoundedCornerShape(8.dp))
                                                            .clickable { if (isShot && img.isNotBlank()) showScreenshotPreviewInDialog = img else if (img.isNotBlank()) previewPath = img }
                                                    ) {
                                                        AsyncImage(
                                                            model = img,
                                                            contentDescription = if (isShot) "截图款" else it.category,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                    Text(
                                                        if (isShot) "截图款·${it.subtype.ifBlank { it.category }}" else it.subtype.ifBlank { it.category },
                                                        fontSize = 9.sp,
                                                        color = if (isShot) AccentTerracotta else TextSecondary,
                                                        maxLines = 1
                                                    )
                                                    Text(
                                                        it.color,
                                                        fontSize = 9.sp,
                                                        color = TextSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                        if (o.reason.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(o.reason, fontSize = 10.sp, color = TextSecondary, maxLines = 2)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        // 本套是否在生成 / 是否已有结果
                                        val thisBusy = shotMatchedBusyIndex == idx
                                        val anyBusy = shotMatchedBusyIndex >= 0
                                        val thisResult = shotMatchedResults[idx]
                                        val thisError = shotMatchedErrors[idx]
                                        OutlinedButton(
                                            onClick = {
                                                if (anyBusy) return@OutlinedButton
                                                if (tryOnRemaining <= 0) {
                                                    android.widget.Toast.makeText(ctx, "今日试穿次数已用完（每天 ${com.mohuan.app.ai.TryOnQuota.MAX_PER_DAY} 次），明天再来吧", android.widget.Toast.LENGTH_LONG).show()
                                                    return@OutlinedButton
                                                }
                                                val ws = o.items.filter { it.id > 0 }
                                                val items = ws.map { it.photoPath to com.mohuan.app.ui.screens.describeItemForTryOn(it) }
                                                if (items.isEmpty()) {
                                                    android.widget.Toast.makeText(ctx, "这套里没有可试穿的衣橱单品", android.widget.Toast.LENGTH_SHORT).show()
                                                } else {
                                                    vm.tryOnMatchedOutfit(o, idx, items)
                                                    android.widget.Toast.makeText(ctx, "正在生成第 ${idx + 1} 套的模特试穿…（约 30 秒）", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            enabled = !anyBusy && thisResult == null,
                                            modifier = Modifier.fillMaxWidth().height(32.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(vertical = 2.dp)
                                        ) {
                                            if (thisBusy) {
                                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                                                Spacer(Modifier.width(4.dp))
                                                Text("试穿生成中…", fontSize = 11.sp, color = AccentTerracotta)
                                            } else if (thisResult != null) {
                                                Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(13.dp), tint = AccentSage)
                                                Spacer(Modifier.width(4.dp))
                                                Text("已生成，点图查看", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentSage)
                                            } else {
                                                Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(13.dp), tint = AccentTerracotta)
                                                Spacer(Modifier.width(4.dp))
                                                Text("模特试穿", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                                            }
                                        }
                                        // 本套的试穿结果：直接显示在这一套卡片里（点图可放大）
                                        if (thisResult != null) {
                                            Spacer(Modifier.height(6.dp))
                                            AsyncImage(
                                                model = thisResult,
                                                contentDescription = "第 ${idx + 1} 套的模特试穿",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(260.dp)
                                                    .background(WarmBeige, RoundedCornerShape(10.dp))
                                                    .clickable { previewPath = thisResult }
                                            )
                                            Text("第 ${idx + 1} 套试穿图 · 点图可放大", fontSize = 10.sp, color = TextSecondary)
                                        }
                                        if (thisError != null && !thisBusy) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(thisError, fontSize = 10.sp, color = DangerRed)
                                        }
                                    }
                                }
                            }
                        } else if (wardrobe.isNotEmpty()) {
                            Text("（暂无衣橱搭配推荐：衣橱里缺少可搭配的单品）", fontSize = 11.sp, color = TextSecondary)
                        }
                        // 试穿后询问：是否加入计划购买清单？（同一张试穿图只问一次，也可再次点按钮）
                        if (lastWishKey != tryOnResult) {
                            lastWishKey = tryOnResult ?: ""
                            Card(
                                colors = CardDefaults.cardColors(containerColor = AccentSage.copy(alpha = 0.12f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text("这件/这套想买吗？", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                wishName = picked.joinToString(" + ") { it.name }
                                                wishCategory = picked.firstOrNull()?.category ?: ""
                                                wishNote = ""
                                                showWishForm = true
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text("想买，加入清单", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = { lastWishKey = "__answered__" },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text("不用了", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    wishName = picked.joinToString(" + ") { it.name }
                                    wishCategory = picked.firstOrNull()?.category ?: ""
                                    wishNote = ""
                                    showWishForm = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.ShoppingBag, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("加入计划购买清单", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    // 衣橱选衣弹窗
    if (showWardrobePicker) {
        WardrobeMultiPickerDialog(
            wardrobe = wardrobe,
            selectedIds = pickedWardrobeIds,
            onConfirm = { ids ->
                pickedWardrobeIds = ids
                showWardrobePicker = false
            },
            onDismiss = { showWardrobePicker = false }
        )
    }

    // 加入计划购买清单表单
    if (showWishForm && tryOnResult != null) {
        AlertDialog(
            onDismissRequest = { showWishForm = false },
            title = { Text("加入计划购买清单") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wishName,
                        onValueChange = { wishName = it },
                        label = { Text("单品名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("备注：在哪看到的？（网址 / 店铺 / 线下门店）", fontSize = 11.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = wishNote,
                        onValueChange = { wishNote = it },
                        placeholder = { Text("例如：淘宝某某店铺、小红书笔记、商场 XX 专柜") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val first = picked.firstOrNull()
                    val shotPath = vm.screenshotPathSnapshot() ?: ""
                    // 用截图路径 + 第一件衣物的位置裁剪出「衣物截图」；裁剪失败就用整张截图
                    val crop = vm.cropNow(shotPath, first) ?: shotPath
                    val wish = WishItem(
                        name = wishName.ifBlank { picked.joinToString(" + ") { it.name }.ifBlank { "未命名单品" } },
                        category = first?.category ?: "",
                        subtype = first?.subtype ?: "",
                        color = first?.color ?: "",
                        note = wishNote,
                        photoPath = crop,
                        tryOnPath = tryOnResult ?: ""
                    )
                    vm.addWishItem(wish)
                    android.widget.Toast.makeText(ctx, "已加入计划购买清单", android.widget.Toast.LENGTH_SHORT).show()
                    showWishForm = false
                }) { Text("加入清单", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showWishForm = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SmallChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                if (selected) AccentTerracotta else WarmCard,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 11.sp, color = if (selected) Color.White else TextSecondary, fontWeight = FontWeight.Bold)
    }
}

/** 衣橱多选弹窗（截图试穿时选配合衣物） */
@Composable
private fun WardrobeMultiPickerDialog(
    wardrobe: List<ClothingItem>,
    selectedIds: Set<Long>,
    onConfirm: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(selectedIds) }
    var query by remember { mutableStateOf("") }
    val filtered = wardrobe.filter { w ->
        query.isBlank() || "${w.category} ${w.subtype} ${w.color} ${w.styleTags} ${w.note}".contains(query.trim(), ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择衣橱衣物配合试穿") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜类型/颜色，如 牛仔裤、黑色", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                    items(filtered, key = { it.id }) { w ->
                        val checked = w.id in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selected = if (checked) selected - w.id else selected + w.id }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { selected = if (checked) selected - w.id else selected + w.id })
                            AsyncImage(
                                model = w.photoPath,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(WarmBeige, RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    "${w.category} · ${w.subtype.ifBlank { "" }} · ${w.color}",
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary
                                )
                                Text(w.season, fontSize = 10.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selected) }) { Text("确定（${selected.size} 件）", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
