package com.mohuan.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mohuan.app.profile.ImageDiagnosis
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 个人形象诊断页：色彩季型（拍肤色）/ 体型（填数据）/ 脸型（AI 识别或手动选）。
 * 结果保存在本地 + 跟随账户同步云端。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(vm: MainViewModel, onBack: () -> Unit) {
    val diagnosis by vm.diagnosis.collectAsState()
    val busy by vm.diagnosisBusy.collectAsState()
    val error by vm.diagnosisError.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // 三张卡片各自的弹窗
    var showSeasonSheet by remember { mutableStateOf(false) }
    var showBodySheet by remember { mutableStateOf(false) }
    var showFaceSheet by remember { mutableStateOf(false) }
    var previewPath by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBeige),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // 顶部标题
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = TextPrimary)
                }
                Column(Modifier.weight(1f)) {
                    Text("个人形象诊断", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("了解自己，推荐更合身、更衬肤色", fontSize = 12.sp, color = TextSecondary)
                }
                if (diagnosis.any) {
                    TextButton(onClick = { vm.clearDiagnosis() }) {
                        Text("清除", fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }
        }

        // 提示：诊断结果会影响推荐
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.10f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "诊断结果会用于穿搭推荐：适合你的颜色加分、不合适的降级；建议只做参考，不喜欢可随时重做或清除。",
                        fontSize = 12.sp, color = TextPrimary, lineHeight = 18.sp
                    )
                }
            }
        }

        if (error != null) {
            item {
                Text(
                    error ?: "",
                    color = DangerRed,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
        }

        // ===== 1. 色彩季型 =====
        item {
            ProfileSectionCard(
                index = "1",
                title = "色彩季型",
                subtitle = "拍一张肤色照片，判断你适合的颜色",
                done = diagnosis.hasSeason,
                resultText = diagnosis.seasonType,
                doneHint = diagnosis.season()?.let { "适合：${it.suited.take(4).joinToString("、")}…" } ?: "",
                onClick = { showSeasonSheet = true }
            )
        }
        // ===== 2. 体型 =====
        item {
            ProfileSectionCard(
                index = "2",
                title = "体型",
                subtitle = "填胸围/腰围/臀围/肩宽（或观感三选）",
                done = diagnosis.hasBody,
                resultText = diagnosis.bodyType,
                doneHint = buildString {
                    if (diagnosis.heightCm > 0) append("身高 ${diagnosis.heightCm}cm · 体重 ${diagnosis.weightKg}kg")
                    if (diagnosis.measurements.any) {
                        if (isNotEmpty()) append(" · ")
                        append(ImageDiagnosis.bodyReason(diagnosis.measurements))
                    }
                },
                onClick = { showBodySheet = true }
            )
        }
        // ===== 3. 脸型 =====
        item {
            ProfileSectionCard(
                index = "3",
                title = "脸型",
                subtitle = "上传一张正面脸部照，AI 识别脸型（也可手动选）",
                done = diagnosis.hasFace,
                resultText = diagnosis.faceShape,
                doneHint = diagnosis.face()?.advice ?: "",
                onClick = { showFaceSheet = true }
            )
        }

        // 诊断结果详情（适合/避免色）
        val season = diagnosis.season()
        if (season != null) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("你的色彩季型：${season.label}", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        Text("适合的颜色", fontSize = 12.sp, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        ColorChipRow(season.suited)
                        Spacer(Modifier.height(10.dp))
                        Text("尽量避免", fontSize = 12.sp, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        ColorChipRow(season.avoid, isAvoid = true)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "肤色读数：L*=${"%.0f".format(diagnosis.skinL)} · a*=${"%.0f".format(diagnosis.skinA)} · b*=${"%.0f".format(diagnosis.skinB)}（仅供参考）",
                            fontSize = 10.sp, color = TextSecondary
                        )
                    }
                }
            }
        }
    }

    // ===== 色彩季型弹窗：拍/选肤色照片 =====
    val seasonPhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val saved = runCatching { com.mohuan.app.data.PhotoStore.saveImage(ctx, uri) }.getOrNull()
            if (!saved.isNullOrBlank()) vm.diagnoseSeason(saved)
        }
    }
    if (showSeasonSheet) {
        AlertDialog(
            onDismissRequest = { showSeasonSheet = false },
            title = { Text("色彩季型诊断") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "请拍摄或选择一张【自然光下的素颜正面照】，让脸部在画面中间、不要开美颜滤镜——系统会读取肤色，判断你的冷暖/明暗/饱和度，给出 12 季型。",
                        fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp
                    )
                    Button(
                        onClick = { seasonPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("选择肤色照片", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("也可以直接手动选季型：", fontSize = 11.sp, color = TextSecondary)
                    // 手动选择：下拉式列表（简化为 FlowRow 按钮太多，这里用可滚动列表）
                    Column(
                        modifier = Modifier
                            .heightIn(max = 200.dp)
                            .fillMaxWidth()
                    ) {
                        ImageDiagnosis.SeasonType.entries.forEach { st ->
                            Text(
                                st.label,
                                fontSize = 12.sp,
                                color = if (diagnosis.seasonType == st.label) AccentTerracotta else TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.setSeasonType(st.label)
                                        showSeasonSheet = false
                                    }
                                    .padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSeasonSheet = false }) { Text("关闭") }
            }
        )
    }

    // ===== 体型弹窗：围度优先，观感三选兜底 =====
    if (showBodySheet) {
        var heightText by remember { mutableStateOf(if (diagnosis.heightCm > 0) diagnosis.heightCm.toString() else "") }
        var weightText by remember { mutableStateOf(if (diagnosis.weightKg > 0) diagnosis.weightKg.toString() else "") }
        var chestText by remember { mutableStateOf(if (diagnosis.chestCm > 0) diagnosis.chestCm.toString() else "") }
        var waistText by remember { mutableStateOf(if (diagnosis.waistCm > 0) diagnosis.waistCm.toString() else "") }
        var hipText by remember { mutableStateOf(if (diagnosis.hipCm > 0) diagnosis.hipCm.toString() else "") }
        var shoulderWText by remember { mutableStateOf(if (diagnosis.shoulderCm > 0) diagnosis.shoulderCm.toString() else "") }
        var shoulder by remember { mutableStateOf(0) }
        var waistSense by remember { mutableStateOf(0) }
        var hipSense by remember { mutableStateOf(0) }
        val m = ImageDiagnosis.Measurements(
            chestText.toIntOrNull() ?: 0,
            waistText.toIntOrNull() ?: 0,
            hipText.toIntOrNull() ?: 0,
            shoulderWText.toIntOrNull() ?: 0
        )
        val measuredType = ImageDiagnosis.classifyBodyByMeasure(m)
        AlertDialog(
            onDismissRequest = { showBodySheet = false },
            title = { Text("体型诊断") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text("① 填围度（cm，推荐）：填了胸/腰/臀/肩宽会自动判断体型", fontSize = 11.sp, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumField("胸围", chestText, Modifier.weight(1f)) { chestText = it }
                        NumField("腰围", waistText, Modifier.weight(1f)) { waistText = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumField("臀围", hipText, Modifier.weight(1f)) { hipText = it }
                        NumField("肩宽", shoulderWText, Modifier.weight(1f)) { shoulderWText = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumField("身高", heightText, Modifier.weight(1f)) { heightText = it }
                        NumField("体重", weightText, Modifier.weight(1f)) { weightText = it }
                    }
                    if (measuredType != null) {
                        Text(
                            "按围度判断：${measuredType.label}（${ImageDiagnosis.bodyReason(m)}）",
                            fontSize = 12.sp, color = AccentSage, fontWeight = FontWeight.Bold
                        )
                    } else if (m.any) {
                        Text("围度还没填完整（胸/腰/臀都要有），或改用下面的观感选择", fontSize = 11.sp, color = TextSecondary)
                    }
                    Text("② 没量过围度？用观感选（兜底）", fontSize = 11.sp, color = TextSecondary)
                    TriChoice("肩膀 vs 臀部", shoulder) { shoulder = it }
                    TriChoice("腰部是否明显收窄", waistSense) { waistSense = it }
                    TriChoice("臀部 vs 肩膀", hipSense) { hipSense = it }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.diagnoseBody(
                            heightCm = heightText.toIntOrNull() ?: 0,
                            weightKg = weightText.toIntOrNull() ?: 0,
                            chestCm = chestText.toIntOrNull() ?: 0,
                            waistCm = waistText.toIntOrNull() ?: 0,
                            hipCm = hipText.toIntOrNull() ?: 0,
                            shoulderCm = shoulderWText.toIntOrNull() ?: 0,
                            shoulder = shoulder,
                            waistSense = waistSense,
                            hipSense = hipSense
                        )
                        showBodySheet = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("生成结果") }
            },
            dismissButton = {
                TextButton(onClick = { showBodySheet = false }) { Text("取消") }
            }
        )
    }

    // ===== 脸型弹窗 =====
    val facePhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val saved = runCatching { com.mohuan.app.data.PhotoStore.saveImage(ctx, uri) }.getOrNull()
            if (!saved.isNullOrBlank()) {
                vm.diagnoseFace(saved) { result ->
                    if (result == null) {
                        android.widget.Toast.makeText(ctx, "AI 没识别出脸型，请手动选一个", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    if (showFaceSheet) {
        AlertDialog(
            onDismissRequest = { showFaceSheet = false },
            title = { Text("脸型诊断") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "上传一张正面脸部照（素颜或淡妆、光线充足），AI 会判断脸型；识别不了也可以直接手动选。",
                        fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp
                    )
                    Button(
                        onClick = { facePhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "识别中…" else "上传照片识别脸型", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("或手动选择：", fontSize = 11.sp, color = TextSecondary)
                    Column {
                        ImageDiagnosis.FaceShape.entries.forEach { fs ->
                            Text(
                                fs.label,
                                fontSize = 13.sp,
                                color = if (diagnosis.faceShape == fs.label) AccentTerracotta else TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.setFaceShape(fs.label)
                                        showFaceSheet = false
                                    }
                                    .padding(vertical = 7.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFaceSheet = false }) { Text("关闭") }
            }
        )
    }

    // 大图预览
    previewPath?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { previewPath = null })
    }
}

@Composable
private fun ProfileSectionCard(
    index: String,
    title: String,
    subtitle: String,
    done: Boolean,
    resultText: String,
    doneHint: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(if (done) AccentSage.copy(alpha = 0.18f) else AccentOrange.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (done) "✓" else index,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (done) AccentSage else AccentOrange
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text(
                    if (done) resultText else subtitle,
                    fontSize = 12.sp,
                    color = if (done) AccentSage else TextSecondary,
                    maxLines = 1
                )
                if (done && doneHint.isNotBlank()) {
                    Text(doneHint, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
                }
            }
            if (done) {
                Text("重做", fontSize = 11.sp, color = AccentTerracotta)
                Spacer(Modifier.width(4.dp))
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ColorChipRow(colors: List<String>, isAvoid: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { c ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(colorToCompose(c), RoundedCornerShape(7.dp))
                        .border(1.dp, Color(0x22000000), RoundedCornerShape(7.dp))
                )
                Text(c, fontSize = 8.sp, color = TextSecondary, maxLines = 1)
            }
        }
    }
}

private fun colorToCompose(name: String): Color {
    val n = name
    return when {
        n.contains("白") -> Color(0xFFF7F4EC)
        n.contains("黑") -> Color(0xFF2B2B2B)
        n.contains("灰") -> Color(0xFF9AA0A6)
        n.contains("红") -> Color(0xFFB23A3A)
        n.contains("粉") -> Color(0xFFE8B4B8)
        n.contains("橙") || n.contains("橘") -> Color(0xFFD98A4A)
        n.contains("黄") -> Color(0xFFE2C25A)
        n.contains("绿") -> Color(0xFF5F8B5A)
        n.contains("蓝") -> Color(0xFF4A6FA5)
        n.contains("紫") -> Color(0xFF8A6DA5)
        n.contains("棕") || n.contains("咖") -> Color(0xFF7A5A44)
        n.contains("驼") || n.contains("杏") || n.contains("卡其") || n.contains("米") || n.contains("燕麦") -> Color(0xFFC8A97E)
        else -> Color(0xFFB9B2A6)
    }
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }) },
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
        ),
        modifier = modifier
    )
}

@Composable
private fun TriChoice(label: String, value: Int, onChange: (Int) -> Unit) {
    Column {
        Text(label, fontSize = 12.sp, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 3.dp)) {
            listOf(-1 to "较窄", 0 to "差不多", 1 to "较宽").forEach { (v, l) ->
                val selected = value == v
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            if (selected) AccentTerracotta else WarmCard,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onChange(v) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(l, fontSize = 11.sp, color = if (selected) Color.White else TextPrimary)
                }
            }
        }
    }
}
