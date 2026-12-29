package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.travel.PackCategory
import com.mohuan.app.travel.TravelDay
import com.mohuan.app.travel.TravelExtra
import com.mohuan.app.travel.TravelPlan
import com.mohuan.app.travel.TripPref
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import com.mohuan.app.weather.GeoResult
import com.mohuan.app.weather.WeatherService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 出行规划页：输入目的地城市 + 出行时间段 → 按目的地天气推荐「带多少衣服 + 怎么搭配 + 特别推荐」。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TravelPlanScreen(vm: MainViewModel, onBack: () -> Unit) {
    val plan by vm.travelPlan.collectAsState()
    val loading by vm.travelLoading.collectAsState()
    val error by vm.travelError.collectAsState()
    val wardrobe by vm.wardrobe.collectAsState()
    val savedPlans by vm.savedTravelPlans.collectAsState()
    val activePlan by vm.activeTravelPlan.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current

    var city by remember { mutableStateOf("") }
    // 「我想带的衣服」：在生成前选择（必带，其余由系统补足）
    var showWardrobePicker by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // 回避的衣物 id（本次规划内有效）
    var avoidedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // 默认：今天出发，2 天后返程
    val sdf = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US) }
    val today = remember { sdf.format(java.util.Date()) }
    val threeDaysLater = remember { sdf.format(java.util.Date(System.currentTimeMillis() + 2L * 24 * 3600 * 1000)) }
    var startDate by remember { mutableStateOf(today) }
    var endDate by remember { mutableStateOf(threeDaysLater) }
    var pref by remember { mutableStateOf(TripPref.GENERAL) }

    // 城市联想
    var suggestions by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val weatherService = remember { WeatherService() }

    fun submit() {
        if (city.isBlank()) return
        avoidedIds = emptySet()
        vm.planTravel(city.trim(), startDate, endDate, pref, shuffle = false, selectedItemIds = selectedIds.toList())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("出行规划", fontWeight = FontWeight.Bold)
                        Text("按目的地天气，帮你算带多少衣服", fontSize = 11.sp, color = TextSecondary)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmBeige)
            )
        },
        containerColor = WarmBeige
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 输入区
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        OutlinedTextField(
                            value = city,
                            onValueChange = { v ->
                                city = v
                                searchJob?.cancel()
                                if (v.isBlank()) {
                                    suggestions = emptyList()
                                    searching = false
                                } else {
                                    searching = true
                                    searchJob = scope.launch {
                                        delay(300)
                                        suggestions = runCatching { weatherService.searchCity(v.trim()) }.getOrDefault(emptyList())
                                        searching = false
                                    }
                                }
                            },
                            placeholder = { Text("目的地城市，如 三亚、哈尔滨", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (suggestions.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(suggestions.take(8)) { g ->
                                    val pure = g.cityName.split(Regex("\\s+")).first()
                                    Box(
                                        modifier = Modifier
                                            .background(AccentSage.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                city = pure
                                                suggestions = emptyList()
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(pure, fontSize = 12.sp, color = AccentSage, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // 出发日期
                            Column(Modifier.weight(1f)) {
                                Text("出发日期", fontSize = 11.sp, color = TextSecondary)
                                Spacer(Modifier.height(3.dp))
                                DatePickerField(date = startDate) { startDate = it }
                            }
                            Column(Modifier.weight(1f)) {
                                Text("返程日期", fontSize = 11.sp, color = TextSecondary)
                                Spacer(Modifier.height(3.dp))
                                DatePickerField(date = endDate) { endDate = it }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text("出行类型", fontSize = 11.sp, color = TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TripPref.entries.forEach { p ->
                                val selected = pref == p
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(
                                            if (selected) AccentTerracotta else WarmBeige,
                                            RoundedCornerShape(9.dp)
                                        )
                                        .clickable { pref = p }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        p.label,
                                        fontSize = 12.sp,
                                        color = if (selected) androidx.compose.ui.graphics.Color.White else TextSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        // 日期范围提示
                        if (startDate > endDate) {
                            Spacer(Modifier.height(6.dp))
                            Text("返程日期不能早于出发日期", fontSize = 11.sp, color = DangerRed)
                        }

                        Spacer(Modifier.height(12.dp))
                        // 我想带的衣服：可选（不影响其他搭配，只是必带 + 围绕它搭配）
                        OutlinedButton(
                            onClick = { showWardrobePicker = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Backpack, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentSage)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (selectedIds.isEmpty()) "我想带的衣服（可选）— 点这里从衣橱选"
                                else "我想带的衣服：已选 ${selectedIds.size} 件（点击修改）",
                                fontSize = 12.sp,
                                color = AccentSage
                            )
                        }
                        if (selectedIds.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                wardrobe.filter { it.id in selectedIds }.take(6).forEach { w ->
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(WarmBeige, RoundedCornerShape(10.dp))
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

                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { submit() },
                            enabled = city.isNotBlank() && !loading && startDate <= endDate,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("正在按目的地天气规划…", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Filled.Luggage, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("生成出行规划", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                        if (error != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(error!!, fontSize = 12.sp, color = DangerRed)
                        }
                    }
                }
            }

            if (plan != null) {
                val p = plan!!
                // 天气概览
                item { TravelWeatherCard(p) }

                // 保存计划（保存后在计划日期内、定位到计划城市时，主页只推荐计划携带的衣物）
                item {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                vm.saveTravelPlan(p.copy(city = p.city))
                                android.widget.Toast.makeText(ctx, "已保存出行计划：到达 ${p.city} 后主页只推荐计划衣物", android.widget.Toast.LENGTH_LONG).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("保存并使用该计划", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { vm.refreshTravelPlan() },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("换一批", fontSize = 12.sp)
                        }
                    }
                }
                // 已保存计划（可删除；删除后不再生效）
                if (savedPlans.isNotEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = WarmCard),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.BookmarkAdded, contentDescription = null, tint = AccentSage, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("已保存的出行计划（${savedPlans.size}）", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                                }
                                Spacer(Modifier.height(6.dp))
                                savedPlans.forEach { sp ->
                                    val isActive = activePlan?.id == sp.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "✈️ ${sp.city} · ${sp.startDate} ~ ${sp.endDate}" + if (isActive) " · 生效中" else "",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isActive) AccentSage else TextPrimary
                                            )
                                            Text(
                                                "携带 ${sp.planItemIds.size - sp.avoidedIds.size} 件" + if (sp.avoidedIds.isNotEmpty()) "（回避 ${sp.avoidedIds.size} 件）" else "",
                                                fontSize = 10.sp, color = TextSecondary
                                            )
                                        }
                                        TextButton(onClick = {
                                            vm.deleteSavedTravelPlan(sp.id)
                                            android.widget.Toast.makeText(ctx, "已删除该出行计划，主页恢复全衣橱推荐", android.widget.Toast.LENGTH_SHORT).show()
                                        }) {
                                            Text("删除", fontSize = 12.sp, color = DangerRed)
                                        }
                                    }
                                }
                                Text(
                                    "说明：计划日期内、App 定位到计划城市时，主页「穿搭推荐」只推荐计划携带的衣物；删除计划后立即恢复全衣橱推荐。",
                                    fontSize = 10.sp, color = TextSecondary, lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }

                // 特别推荐（先显示，醒目）
                if (p.specialItems.isNotEmpty()) {
                    item {
                        Text("🌟 特别推荐（目的地需要，但衣橱里没有）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                    }
                    items(p.specialItems) { extra ->
                        TravelExtraCard(extra)
                    }
                }

                // 携带清单（每件可点「回避」→ 换一件同类）
                if (p.packingList.isNotEmpty()) {
                    item {
                        Text("🧳 携带清单", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                    }
                    items(p.packingList) { pc ->
                        PackCategoryCard(
                            pc = pc,
                            avoidedIds = avoidedIds,
                            onAvoid = { id ->
                                avoidedIds = avoidedIds + id
                                vm.avoidTravelItem(id)
                                android.widget.Toast.makeText(ctx, "已回避该衣物，正在自动换一件同类…", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }

                // 推荐搭配
                if (p.outfits.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("👗 行程中推荐搭配", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.refreshTravelPlan() }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("换一批", fontSize = 12.sp)
                            }
                        }
                    }
                    items(p.outfits.size) { idx ->
                        TravelOutfitRow(p.outfits[idx], idx)
                    }
                }

                // 提示
                items(p.tips) { tip ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.08f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(tip, fontSize = 12.sp, color = TextPrimary, modifier = Modifier.padding(10.dp), lineHeight = 18.sp)
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    // 选「我想带的衣服」的弹窗（多选）
    if (showWardrobePicker) {
        TravelWardrobePickerDialog(
            wardrobe = wardrobe,
            selectedIds = selectedIds,
            onConfirm = { ids ->
                selectedIds = ids
                showWardrobePicker = false
            },
            onDismiss = { showWardrobePicker = false }
        )
    }
}

/** 出行规划：多选「我想带的衣服」的弹窗 */
@Composable
private fun TravelWardrobePickerDialog(
    wardrobe: List<com.mohuan.app.data.ClothingItem>,
    selectedIds: Set<Long>,
    onConfirm: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(selectedIds) }
    var query by remember { mutableStateOf("") }
    val filtered = wardrobe.filter { w ->
        val kw = query.trim()
        kw.isBlank() || "${w.category} ${w.subtype} ${w.color} ${w.styleTags} ${w.note}".contains(kw, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("我想带的衣服（可多选）") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜类型/颜色，如 毛衣、牛仔裤", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.id }) { w ->
                        val checked = w.id in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selected = if (checked) selected - w.id else selected + w.id }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                selected = if (checked) selected - w.id else selected + w.id
                            })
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerField(date: String, onDate: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val parts = date.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
    val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(WarmBeige, RoundedCornerShape(10.dp))
            .clickable { show = true }
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(14.dp), tint = TextSecondary)
            Spacer(Modifier.width(5.dp))
            Text(date, fontSize = 13.sp, color = TextPrimary)
        }
    }
    if (show) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = java.util.Calendar.getInstance().apply {
                set(y, m - 1, d)
            }.timeInMillis
        )
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = state.selectedDateMillis
                    if (ms != null) {
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                        onDate(sdf.format(java.util.Date(ms)))
                    }
                    show = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("取消") } }
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun TravelWeatherCard(p: TravelPlan) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("${p.city} · ${p.startDate} ~ ${p.endDate}（${p.days} 天）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "行程期间气温 ${p.avgMin.toInt()}~${p.avgMax.toInt()}℃" +
                    (if (p.hasRain) " · 有降雨" else "") +
                    (if (p.hasSnow) " · 有降雪" else "") +
                    (if (p.hasHeat) " · 白天偏热" else "") +
                    (if (p.hasCold) " · 早晚偏冷" else ""),
                fontSize = 12.sp, color = TextSecondary
            )
            if (p.days_weather.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(p.days_weather) { day ->
                        Column(
                            modifier = Modifier
                                .background(WarmBeige, RoundedCornerShape(10.dp))
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(dayLabel(day), fontSize = 10.sp, color = TextSecondary)
                            Text(weatherEmoji(day), fontSize = 16.sp)
                            Text("${day.tempMin.toInt()}~${day.tempMax.toInt()}°", fontSize = 10.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(day: TravelDay): String {
    // 2026-12-30 → 12/30
    val parts = day.date.split("-")
    return if (parts.size >= 3) "${parts[1].toIntOrNull() ?: 1}/${parts[2].toIntOrNull() ?: 1}" else day.date.takeLast(5)
}

private fun weatherEmoji(day: TravelDay): String = when {
    day.condition.isSnowy -> "❄️"
    day.condition == com.mohuan.app.weather.WeatherCondition.THUNDERSTORM -> "⛈️"
    day.isRainy -> "🌧️"
    day.condition == com.mohuan.app.weather.WeatherCondition.CLEAR -> "☀️"
    day.condition == com.mohuan.app.weather.WeatherCondition.CLOUDY -> "☁️"
    else -> "⛅"
}

@Composable
private fun TravelExtraCard(extra: TravelExtra) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(extra.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                Text(extra.reason, fontSize = 12.sp, color = TextSecondary, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun PackCategoryCard(
    pc: PackCategory,
    avoidedIds: Set<Long> = emptySet(),
    onAvoid: (Long) -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${pc.category} · ${pc.items.size} 件", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                if (pc.note.isNotBlank()) {
                    Text(pc.note, fontSize = 10.sp, color = TextSecondary, maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pc.items.take(5).forEach { pi ->
                    val avoided = pi.item.id in avoidedIds
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ClothingThumb(pi.item)
                        // 「回避」按钮：小尺寸，点了之后系统自动换成同类的另一件
                        Box(
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .background(
                                    if (avoided) AccentOrange.copy(alpha = 0.15f) else WarmBeige,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable(enabled = !avoided) { onAvoid(pi.item.id) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                if (avoided) "已回避" else "回避",
                                fontSize = 9.sp,
                                color = if (avoided) AccentOrange else TextSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            if (pc.items.size > 5) {
                Spacer(Modifier.height(4.dp))
                Text("… 共 ${pc.items.size} 件", fontSize = 11.sp, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun TravelOutfitRow(outfit: com.mohuan.app.recommend.Outfit, idx: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(AccentTerracotta.copy(alpha = 0.12f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                }
                Spacer(Modifier.width(8.dp))
                Text(outfit.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                if (outfit.style.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .background(AccentSage.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(outfit.style, fontSize = 10.sp, color = AccentSage)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                outfit.items.take(4).forEach { it -> ClothingThumb(it, Modifier.weight(1f)) }
            }
            if (outfit.reason.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(outfit.reason, fontSize = 11.sp, color = TextSecondary, maxLines = 2)
            }
        }
    }
}
