package com.mohuan.app.ui.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import com.mohuan.app.weather.GeoResult
import com.mohuan.app.weather.WeatherService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutfitScreen(
    vm: MainViewModel,
    onAdd: () -> Unit,
    onRequestLocation: (afterGrant: () -> Unit) -> Unit
) {
    val weather by vm.weather.collectAsState()
    val recommendation by vm.recommendation.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val season by vm.currentSeason.collectAsState()
    val wardrobe by vm.wardrobe.collectAsState()
    val isToday by vm.isTodayRecommend.collectAsState()
    val anchorRecommendation by vm.anchorRecommendation.collectAsState()
    val scenarioRecommendation by vm.scenarioRecommendation.collectAsState()
    val scenarioQuery by vm.scenarioQuery.collectAsState()
    val scenarioLoading by vm.scenarioLoading.collectAsState()
    var showCityDialog by remember { mutableStateOf(false) }
    var showAnchorPicker by remember { mutableStateOf(false) }
    // 主界面场景搜索输入框的本地文本
    var scenarioInput by remember { mutableStateOf("") }
    var showScreenshotDialog by remember { mutableStateOf(false) }
    // 根据主页定位位置 + 气温 + 日期推断出的当前季节（选衣弹窗进入时自动定位到它）
    val inferredSeasonTop by vm.inferredSeason.collectAsState()
    // 今天已经「今天穿这套」过的搭配衣物集合（用于置顶排序 + 卡片按钮状态）
    val wearRecordsTop by vm.wearRecords.collectAsState()
    val todayStrTop = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    }
    val wornTodayKeys = remember(wearRecordsTop, todayStrTop) {
        wearRecordsTop.filter { it.date == todayStrTop }.map { it.idList().toSet() }.toSet()
    }
    // 排序助手：今天点过「今天穿这套」的搭配自动排到最前面（在 LazyColumn 外计算，避免 lambda 内调用 remember）
    fun sortedByWorn(list: List<Outfit>): List<Outfit> =
        list.sortedByDescending { o -> if (o.items.map { it.id }.toSet() in wornTodayKeys) 1 else 0 }
    val scenarioOrdered = remember(scenarioRecommendation, wornTodayKeys) {
        sortedByWorn(scenarioRecommendation?.outfits ?: emptyList())
    }
    val anchorOrdered = remember(anchorRecommendation, wornTodayKeys) {
        sortedByWorn(anchorRecommendation?.outfits ?: emptyList())
    }
    val outfitsOrdered = remember(recommendation, wornTodayKeys) {
        sortedByWorn(recommendation?.outfits ?: emptyList())
    }

    if (showCityDialog) {
        CityInputDialog(
            onConfirm = { city ->
                showCityDialog = false
                vm.refreshByCity(city)
            },
            onSelectGeo = { geo ->
                showCityDialog = false
                // 点联想候选：直接用经纬度查天气，纯净城市名取空格前部分
                val pureName = geo.cityName.split(Regex("\\s+")).first()
                vm.refreshByCityGeo(pureName, geo.latitude, geo.longitude)
            },
            onDismiss = { showCityDialog = false }
        )
    }

    if (showAnchorPicker) {
        AnchorPickerDialog(
            wardrobe = wardrobe,
            inferredSeason = inferredSeasonTop,
            onSelect = { item ->
                showAnchorPicker = false
                vm.recommendForItem(item)
            },
            onDismiss = { showAnchorPicker = false },
            onOpenScreenshot = {
                showAnchorPicker = false
                showScreenshotDialog = true
            }
        )
    }

    if (showScreenshotDialog) {
        ScreenshotTryOnDialog(
            vm = vm,
            wardrobe = wardrobe,
            onDismiss = {
                showScreenshotDialog = false
                vm.clearScreenshotState()
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBeige),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            HeroHeader(
                weather = weather,
                loading = loading,
                error = error,
                onLocate = { onRequestLocation { vm.refreshWithAutoLocation() } },
                onSwitchCity = { showCityDialog = true }
            )
        }

        item {
            SeasonSelector(season, isToday) { vm.selectSeasonOrToday(it) }
        }

        item {
            // 场景搜索：输入「要去哪/去干嘛」，筛选合适搭配
            ScenarioSearchBar(
                value = scenarioInput,
                loading = scenarioLoading,
                onValueChange = {
                    scenarioInput = it
                    // 清空输入时同时清掉搜索结果
                    if (it.isBlank()) vm.clearScenarioSearch()
                },
                onSearch = {
                    if (scenarioInput.isNotBlank()) vm.searchByScenario(scenarioInput)
                }
            )
        }

        // 场景搜索结果
        if (scenarioQuery.isNotBlank() && scenarioRecommendation != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "适合「${scenarioQuery}」的搭配 · 共 ${scenarioRecommendation!!.outfits.size} 套",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 2
                    )
                    TextButton(
                        onClick = {
                            vm.clearScenarioSearch()
                            scenarioInput = ""
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("收起", fontSize = 13.sp)
                    }
                }
            }
            items(scenarioOrdered) { outfit ->
                OutfitCard(outfit, vm)
            }
            scenarioRecommendation!!.tips.forEach { tip ->
                item { TipRow(tip) }
            }
        }

        item {
            AnchorPickCard(
                enabled = wardrobe.isNotEmpty(),
                onClick = { showAnchorPicker = true }
            )
        }

        if (anchorRecommendation != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "为你选的衣服搭配 · 共 ${anchorRecommendation!!.outfits.size} 套",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 2
                    )
                    // 看完搭配后一键恢复默认推荐
                    TextButton(
                        onClick = { vm.clearAnchorRecommendation() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("恢复默认", fontSize = 13.sp)
                    }
                }
            }
            item {
                RefreshRow(
                    text = "换一批（围绕这件衣服再推荐一批）",
                    onClick = { vm.refreshOutfits() }
                )
            }
            items(anchorOrdered) { outfit ->
                OutfitCard(outfit, vm)
            }
            anchorRecommendation!!.tips.forEach { tip ->
                item { TipRow(tip) }
            }
        }

        if (recommendation != null && recommendation!!.outfits.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "为你推荐 · 共 ${recommendation!!.outfits.size} 套",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 2
                    )
                    TextButton(
                        onClick = { vm.refreshOutfits() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("刷新一批", fontSize = 13.sp)
                    }
                }
            }
            // 今天点过「今天穿这套」的搭配：自动排到最前面
            items(outfitsOrdered) { outfit ->
                OutfitCard(outfit, vm)
            }
            recommendation!!.tips.forEach { tip ->
                item { TipRow(tip) }
            }
        } else {
            item {
                EmptyWardrobeCard(
                    onAdd = onAdd,
                    isReallyEmpty = wardrobe.isEmpty(),
                    noMatchForSeason = !isToday && wardrobe.isNotEmpty()
                )
            }
            // 空结果时也展示 tips（例如「衣橱中还没有适合夏季的衣物」），让用户知道原因
            recommendation?.tips?.forEach { tip ->
                item { TipRow(tip) }
            }
        }
    }
}

/** 「换一批」按钮行：位于搭配列表上方，点一下刷新一批新的搭配 */
@Composable
private fun RefreshRow(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp)
    }
}

/**
 * 主界面「场景搜索」输入框：输入「我要去哪/去干嘛」，点搜索筛选合适搭配。
 */
@Composable
private fun ScenarioSearchBar(
    value: String,
    loading: Boolean,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text("要去哪/去干嘛？如 上班、约会、去三亚", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (value.isNotBlank()) {
                    IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Clear, contentDescription = "清除", modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = onSearch,
            enabled = value.isNotBlank() && !loading,
            colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                Text("搜索", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HeroHeader(
    weather: com.mohuan.app.weather.WeatherInfo?,
    loading: Boolean,
    error: String?,
    onLocate: () -> Unit,
    onSwitchCity: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(
                    colors = listOf(GradientTop, GradientMid, GradientBottom),
                    start = Offset(0f, 0f),
                    end = Offset(1000f, 800f)
                )
            )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("今日穿搭", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (weather != null) weather.cityName else "等待定位",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp
                    )
                }
                OutlinedButton(
                    onClick = onLocate,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("定位", fontSize = 13.sp)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onSwitchCity,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Filled.LocationCity, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("城市", fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(24.dp))

            if (loading) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
            } else if (weather != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "${weather.temperature.toInt()}",
                        color = Color.White,
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 64.sp
                    )
                    Text(
                        "℃",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(weather.weatherDesc, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("体感 ${weather.feelsLike.toInt()}℃", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroMetric("今日", "${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃")
                    HeroMetric("湿度", "${weather.humidity}%")
                    HeroMetric("降水", "${weather.precipProbability}%")
                }

                // 降水/异常天气时间线
                if (weather.hasPrecipTimeline) {
                    Spacer(Modifier.height(18.dp))
                    PrecipTimeline(weather)
                }
            } else if (error != null) {
                Text(error, color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Text("点右上角「定位」重新获取位置", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            } else {
                Text("点击「定位」获取天气", color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String) {
    Column(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
    )
}

@Composable
private fun SeasonSelector(current: Season, isToday: Boolean, onSelect: (Season) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(
            "选择季节",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = WarmCard),
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column {
                // 今日推荐：按当前实时气温，把所有能搭的都搭配出来
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isToday) AccentOrange else AccentOrange.copy(alpha = 0.12f),
                            RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .clickable { onSelect(Season.ALL_SEASON) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.WbSunny,
                            contentDescription = null,
                            tint = if (isToday) Color.White else AccentOrange,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "今日推荐 · 按当前气温",
                            color = if (isToday) Color.White else AccentOrange,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // 只展示具体四季，「四季通用」由上方「今日推荐」承载
                    Season.entries.filter { it != Season.ALL_SEASON }.forEach { s ->
                        val selected = !isToday && s == current
                        Box(
                            modifier = Modifier
                                .background(
                                    if (selected) AccentTerracotta else Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelect(s) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                s.label,
                                color = if (selected) Color.White else TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun AnchorPickCard(enabled: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(AccentSage.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Checkroom, contentDescription = null, tint = AccentSage, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("选一件衣服来搭配", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text(
                    if (enabled) "从衣橱选一件，或「截图试同款」上传手机截图" else "先添加衣物后才能使用",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * 选衣弹窗：顶部带「全部/春/夏/秋/冬」季节筛选，用户点选一件，围绕它生成搭配。
 */
@Composable
private fun AnchorPickerDialog(
    wardrobe: List<ClothingItem>,
    onSelect: (ClothingItem) -> Unit,
    onDismiss: () -> Unit,
    onOpenScreenshot: () -> Unit = {},
    // 进入时自动定位到的季节（按主页定位位置推断出来的当前季节）
    inferredSeason: Season = Season.ALL_SEASON
) {
    // 顶部 Tab：0 = 从衣橱选衣服，1 = 截图试同款
    var tab by remember { mutableStateOf(0) }
    // 当前筛选季节：默认 = 根据主页定位位置推断出的当前季节（可手动改成 全部/春夏秋冬）
    var filterSeason by remember { mutableStateOf<Season?>(inferredSeason.takeIf { it != Season.ALL_SEASON }) }
    // 搜索词：按 颜色 / 风格 / 细分 / 类别 过滤
    var query by remember { mutableStateOf("") }

    val kw = query.trim()
    // 类型/品类近义词表：用户输入口语词（如「毛衣」「羽绒」「裤子」「鞋」）也能命中对应的类型/类别
    val typeSynonyms = mapOf(
        // —— 上装 ——
        "毛衣" to listOf("毛衣", "针织衫", "针织"), "针织" to listOf("针织衫", "针织", "毛衣"),
        "卫衣" to listOf("卫衣"), "t恤" to listOf("T恤", "长袖T恤", "T恤"),
        "衬衫" to listOf("衬衫", "Polo衫", "Polo"), "polo" to listOf("Polo衫", "Polo", "衬衫"),
        "长袖" to listOf("长袖T恤", "长袖"), "短袖" to listOf("短袖", "T恤"),
        "背心" to listOf("背心"), "马甲" to listOf("马甲", "羽绒马甲"),
        "内搭" to listOf("保暖内搭", "内搭", "打底"),
        // —— 外套 ——
        "羽绒" to listOf("羽绒服", "羽绒"), "棉服" to listOf("棉服"), "大衣" to listOf("呢大衣", "大衣"),
        "风衣" to listOf("风衣"), "夹克" to listOf("夹克"), "西装" to listOf("西装外套", "西装"),
        "牛仔" to listOf("牛仔外套", "牛仔裤", "牛仔"), "开衫" to listOf("针织开衫", "开衫"),
        "外套" to listOf("外套"),
        // —— 下装 ——
        "牛仔裤" to listOf("牛仔裤"), "休闲裤" to listOf("休闲裤", "休闲"),
        "卫裤" to listOf("卫裤", "运动裤"), "运动裤" to listOf("运动裤", "卫裤"),
        "西裤" to listOf("西裤", "休闲裤"), "工装" to listOf("工装裤", "工装"),
        "短裤" to listOf("短裤"), "裙子" to listOf("半身裙", "长裙", "短裙", "裙"),
        "裤" to listOf("牛仔裤", "休闲裤", "卫裤", "西裤", "运动裤", "工装裤", "短裤", "裤"),
        // —— 连衣裙 ——
        "连衣裙" to listOf("长裙", "短裙", "连衣裙", "裙"), "长裙" to listOf("长裙", "连衣裙"),
        "短裙" to listOf("短裙", "连衣裙"),
        // —— 鞋子 ——
        "鞋" to listOf("运动鞋", "皮鞋", "靴子", "休闲鞋", "凉鞋", "拖鞋", "鞋"),
        "运动鞋" to listOf("运动鞋"), "皮鞋" to listOf("皮鞋"), "靴子" to listOf("靴子", "靴"),
        "靴" to listOf("靴子", "靴"), "休闲鞋" to listOf("休闲鞋"), "凉鞋" to listOf("凉鞋", "拖鞋"),
        "拖鞋" to listOf("拖鞋", "凉鞋"),
        // —— 配饰 ——
        "围巾" to listOf("围巾"), "帽子" to listOf("帽子", "帽"), "包" to listOf("包"),
        "手套" to listOf("手套"), "配饰" to listOf("配饰"),
    )
    // 把搜索词展开成「原文 + 近义词」列表；先做整词查表，再按包含匹配补全（如「我要找毛衣」→ 含「毛衣」）
    val terms = mutableListOf(kw)
    if (kw.isNotBlank()) {
        typeSynonyms[kw]?.let { terms.addAll(it) }
        typeSynonyms.forEach { (key, vals) ->
            if (kw.contains(key, ignoreCase = true)) terms.addAll(vals)
        }
    }
    val filtered = wardrobe.filter { item ->
        val seasonOk = filterSeason == null || Season.matches(item.season, filterSeason!!)
        val hay = listOf(
            item.color, item.styleTags, item.subtype, item.category, item.note
        ).joinToString(" ")
        val kwOk = kw.isBlank() || terms.any { t -> t.isNotBlank() && hay.contains(t, ignoreCase = true) }
        seasonOk && kwOk
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(if (tab == 0) "选一件衣服来搭配" else "截图试同款")
                Spacer(Modifier.height(8.dp))
                // 两个 Tab：从衣橱选 / 截图试同款
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WarmBeige, RoundedCornerShape(10.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("👗 从衣橱选", "📷 截图试同款").forEachIndexed { idx, label ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (tab == idx) AccentTerracotta else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { tab = idx }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (tab == idx) Color.White else TextSecondary
                            )
                        }
                    }
                }
            }
        },
        text = {
            if (tab == 1) {
                // 截图试同款：一个按钮，点击直接弹出手机相册选截图
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "上传一张手机截图（商品页 / 穿搭图），AI 会识别图上的衣物并把它穿到你身上，还能配衣橱里最合适的衣服和鞋子。",
                        fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp
                    )
                    Button(
                        onClick = onOpenScreenshot,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("从相册选择截图", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (wardrobe.isEmpty()) {
                Text("衣橱还是空的，请先添加衣物", color = TextSecondary)
            } else {
                Column {
                    // 搜索框：输入颜色/风格搜索衣物
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜类型/颜色/风格，如 毛衣、蓝色、休闲", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (query.isNotBlank()) {
                                IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.Clear, contentDescription = "清除", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    )

                    // 季节筛选条：全部 + 春夏秋冬
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf<Season?>(null, Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER)
                            .forEach { s ->
                                val selected = filterSeason == s
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(
                                            if (selected) AccentTerracotta else WarmBeige,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { filterSeason = s }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        s?.label ?: "全部",
                                        fontSize = 12.sp,
                                        color = if (selected) Color.White else TextSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                    }

                    if (filtered.isEmpty()) {
                        Text(
                            if (kw.isNotBlank()) "没找到匹配「$kw」的衣物" else "该季节下暂无衣物",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                        ) {
                            items(filtered) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(item) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = item.photoPath,
                                        contentDescription = item.category,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .background(WarmBeige, RoundedCornerShape(10.dp))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            listOfNotNull(item.subtype.ifBlank { item.category }, item.color)
                                                .joinToString(" · "),
                                            fontSize = 14.sp,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            listOfNotNull(
                                                item.category,
                                                item.season,
                                                item.styleTags.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            fontSize = 11.sp,
                                            color = TextSecondary
                                        )
                                    }
                                }
                                HorizontalDivider(color = DividerColor, thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutfitCard(outfit: Outfit, vm: MainViewModel) {
    // 点击缩略图 → 全屏大图查看（可双指缩放）
    var viewerPath by remember { mutableStateOf<String?>(null) }
    viewerPath?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { viewerPath = null })
    }

    // ===== 模特试穿 =====
    val tryOnGenerating by vm.tryOnGenerating.collectAsState()
    val tryOnResults by vm.tryOnResults.collectAsState()
    val tryOnRemaining by vm.tryOnRemaining.collectAsState()
    val hasModelPhoto by vm.hasModelPhoto.collectAsState()
    var showTryOnPreview by remember { mutableStateOf<String?>(null) }
    // 这套搭配的指纹：衣物 id 排序拼起来 → 同一套搭配缓存复用，不重复消耗次数
    val tryOnKey = remember(outfit.items) {
        outfit.items.map { it.id }.sorted().joinToString("-").let { "tryon_" + it.hashCode().toString().replace("-", "n") }
    }
    val tryOnPath = tryOnResults[tryOnKey]
    val tryOnBusy = tryOnGenerating == tryOnKey
    val tryOnErrorMap by vm.tryOnError.collectAsState()
    val tryOnError = tryOnErrorMap[tryOnKey]
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 试穿预览大图（可缩放）
    showTryOnPreview?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { showTryOnPreview = null })
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(AccentTerracotta.copy(alpha = 0.1f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Style, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(outfit.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                    Text(outfit.reason, fontSize = 12.sp, color = TextSecondary, maxLines = 2)
                }
                if (outfit.score > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .background(AccentSage.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "协调 ${outfit.score}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentSage
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (outfit.items.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    outfit.items.take(4).forEach { item ->
                        ClothingThumb(item, Modifier.weight(1f), onClick = { viewerPath = item.photoPath })
                    }
                }
            }

            if (outfit.tags.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    outfit.tags.take(3).forEach { tag ->
                        Box(
                            modifier = Modifier
                                .background(AccentSage.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(tag, fontSize = 11.sp, color = AccentTerracotta)
                        }
                    }
                }
            }

            // 风格 + 适用场景（AI 输出）
            if (outfit.style.isNotBlank() || outfit.scenes.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                if (outfit.style.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("风格", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .background(AccentTerracotta.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(outfit.style, fontSize = 12.sp, color = AccentTerracotta, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (outfit.scenes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    // 场景可能较多，用自动换行布局
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("场景", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterVertically))
                        outfit.scenes.forEach { scene ->
                            Box(
                                modifier = Modifier
                                    .background(AccentOrange.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(scene, fontSize = 11.sp, color = TextPrimary)
                            }
                        }
                    }
                }
            }

            // ===== 今天穿这套（记录穿着 → 统计闲置率）=====
            // 放在搭配图片下方右侧，小尺寸避免误触；可点击记录，也可再次点击取消
            val wearRecords by vm.wearRecords.collectAsState()
            val todayStr = remember {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            }
            val wornToday = remember(wearRecords, todayStr) {
                wearRecords.any { it.date == todayStr && outfit.items.isNotEmpty() && it.idList().size == outfit.items.size && outfit.items.all { o -> o.id in it.idList() } }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                // 小按钮（右对齐）：点击记录 / 再点取消
                Box(
                    modifier = Modifier
                        .background(
                            if (wornToday) AccentSage.copy(alpha = 0.14f) else AccentTerracotta.copy(alpha = 0.10f),
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = outfit.items.isNotEmpty()) {
                            val ids = outfit.items.map { it.id }
                            if (wornToday) {
                                vm.removeWearToday(ids) { ok ->
                                    android.widget.Toast.makeText(
                                        ctx,
                                        if (ok) "已取消今日穿着记录" else "取消失败，请重试",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            } else {
                                vm.recordWear(ids, outfit.name) { ok ->
                                    if (ok) {
                                        android.widget.Toast.makeText(ctx, "已记录：今天穿这套 👌", android.widget.Toast.LENGTH_SHORT).show()
                                    } else {
                                        android.widget.Toast.makeText(ctx, "记录失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (wornToday) Icons.Filled.CheckCircle else Icons.Filled.EventAvailable,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (wornToday) AccentSage else AccentTerracotta
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            if (wornToday) "今天已穿 ✓ 点此取消" else "今天穿这套",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (wornToday) AccentSage else AccentTerracotta
                        )
                    }
                }
            }

            // ===== 模特试穿 =====
            Spacer(Modifier.height(12.dp))
            when {
                // 已生成过：不再占地方展示大图 —— 只显示两枚按钮「查看 / 重新生成」
                tryOnPath != null -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showTryOnPreview = tryOnPath },
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("查看", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                        }
                        OutlinedButton(
                            onClick = {
                                if (tryOnRemaining <= 0) {
                                    android.widget.Toast.makeText(
                                        ctx,
                                        "今日试穿次数已用完（每天 ${com.mohuan.app.ai.TryOnQuota.MAX_PER_DAY} 次），明天再来",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    val items = outfit.items.map { it.photoPath to describeItem(it) }
                                    vm.regenerateTryOn(tryOnKey, items)
                                }
                            },
                            enabled = !tryOnBusy,
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (tryOnBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                                Spacer(Modifier.width(6.dp))
                                Text("生成中…", fontSize = 13.sp, color = AccentTerracotta)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("重新生成", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                            }
                        }
                    }
                }
                // 正在生成
                tryOnBusy -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = AccentTerracotta
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "正在把这一套穿到模特身上，实拍级生成中，请稍候…",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
                // 未生成：按钮
                else -> {
                    OutlinedButton(
                        onClick = {
                            if (!hasModelPhoto) {
                                android.widget.Toast.makeText(
                                    ctx,
                                    "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                return@OutlinedButton
                            }
                            when {
                                outfit.items.isEmpty() -> {
                                    android.widget.Toast.makeText(ctx, "这套搭配没有衣物，无法试穿", android.widget.Toast.LENGTH_SHORT).show()
                                }
                                tryOnRemaining <= 0 -> {
                                    android.widget.Toast.makeText(
                                        ctx,
                                        "今日试穿次数已用完（每天 ${com.mohuan.app.ai.TryOnQuota.MAX_PER_DAY} 次），明天再来",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                                else -> {
                                    val items = outfit.items.map { it.photoPath to describeItem(it) }
                                    vm.tryOnOutfit(tryOnKey, items)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Checkroom, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "模特试穿 · 今日剩 $tryOnRemaining 次",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentTerracotta
                        )
                    }
                }
            }
            // 失败提示（只显示这一套搭配自己的失败）
            if (tryOnError != null && !tryOnBusy) {
                Spacer(Modifier.height(4.dp))
                Text(tryOnError!!, fontSize = 11.sp, color = AccentTerracotta)
            }
        }
    }
}

/** 给衣物生成一句描述（试穿指令里用），如「上装-白色卫衣」「中间层马甲-黑色马甲」 */
internal fun describeItemForTryOn(item: ClothingItem): String = describeItem(item)

private fun describeItem(item: ClothingItem): String {
    val isVest = com.mohuan.app.recommend.Layering.isVest(item)
    val role = when {
        isVest -> "中间层马甲"   // 马甲：内搭之外、外套之内
        item.category == "上装" -> "上装"
        item.category == "下装" -> "下装"
        item.category == "外套" -> "外套（最外层）"
        item.category == "连衣裙" -> "连衣裙"
        item.category == "鞋子" -> "鞋子"
        item.category == "配饰" -> "配饰"
        else -> "衣物"
    }
    val type = when {
        item.subtype.isNotBlank() && item.subtype != "未细分" -> item.subtype
        else -> item.category
    }
    val color = if (item.color.isNotBlank() && item.color != "未识别") item.color else ""
    return "$role-${color}${type}"
}

@Composable
fun ClothingThumb(item: ClothingItem, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AsyncImage(
            model = item.photoPath,
            contentDescription = item.category,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(WarmBeige, RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.height(4.dp))
        Text(
            item.category,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun TipRow(tip: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.08f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(tip, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
    }
}

@Composable
private fun EmptyWardrobeCard(onAdd: () -> Unit, isReallyEmpty: Boolean, noMatchForSeason: Boolean = false) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.Checkroom, contentDescription = null, tint = AccentSage, modifier = Modifier.size(52.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    isReallyEmpty -> "衣橱还是空的"
                    noMatchForSeason -> "这个季节暂无合适搭配"
                    else -> "暂无推荐结果"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    isReallyEmpty -> "先拍照录入衣物，再获取天气即可推荐穿搭"
                    noMatchForSeason -> "衣橱里没有该季节的衣物，可换个季节或先添加应季衣物"
                    else -> "先获取天气，为你推荐穿搭"
                },
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAdd,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                shape = RoundedCornerShape(24.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("添加衣物", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CityInputDialog(
    onConfirm: (String) -> Unit,
    onSelectGeo: (GeoResult) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val weatherService = remember { WeatherService() }

    // 输入防抖：停顿 300ms 后触发城市联想
    fun onTextChange(value: String) {
        text = value
        searchJob?.cancel()
        if (value.isBlank()) {
            suggestions = emptyList()
            searching = false
            return
        }
        searching = true
        searchJob = scope.launch {
            delay(300)
            val result = weatherService.searchCity(value.trim())
            suggestions = result
            searching = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换城市") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { onTextChange(it) },
                    label = { Text("输入城市名，如 北京") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                // 联想提示列表
                if (searching) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                        Spacer(Modifier.width(8.dp))
                        Text("搜索中…", color = TextSecondary, fontSize = 13.sp)
                    }
                } else if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        suggestions.forEach { s ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        text = s.cityName
                                        suggestions = emptyList()
                                        onSelectGeo(s)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = AccentSage, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(s.cityName, fontSize = 14.sp, color = TextPrimary)
                            }
                            HorizontalDivider(color = DividerColor, thickness = 0.5.dp)
                        }
                    }
                } else if (text.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("未找到匹配城市，请检查输入", color = TextSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                enabled = text.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta)
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 降水/异常天气时间线：展示当天降水时间段（几点到几点），在 24 小时轴上高亮显示
 */
@Composable
private fun PrecipTimeline(weather: com.mohuan.app.weather.WeatherInfo) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Umbrella, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("降水时间", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))

        // 24 小时横向时间轴（带高亮降水区间）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 12.dp)
        ) {
            Column {
                // 轨道：用 BoxWithConstraints 按小时比例高亮降水区间
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                ) {
                    val trackWidthPx = constraints.maxWidth
                    // 背景轨道
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                    )
                    // 高亮降水区间
                    weather.precipSegments.forEach { seg ->
                        val startFrac = (seg.startHour.toFloat() / 24f).coerceIn(0f, 1f)
                        val endFrac = ((seg.endHour + 1).toFloat() / 24f).coerceIn(0f, 1f)
                        val startPx = startFrac * trackWidthPx
                        val widthPx = ((endFrac - startFrac) * trackWidthPx).coerceAtLeast(8f)
                        Box(
                            modifier = Modifier
                                .offset(x = with(LocalDensity.current) { startPx.toDp() })
                                .width(with(LocalDensity.current) { widthPx.toDp() })
                                .height(8.dp)
                                .background(AccentOrange, RoundedCornerShape(4.dp))
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                // 刻度：0、6、12、18、24
                Row(Modifier.fillMaxWidth()) {
                    listOf("0", "6", "12", "18", "24").forEach { t ->
                        Text(
                            t + "时",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 10.sp,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 各降水时间段标签
        weather.precipSegments.forEach { seg ->
            val label = "${seg.startHour}时 ~ ${seg.endHour}时"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.WaterDrop, contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "$label ${seg.condition.label} · 降水概率最高 ${seg.maxProb}%",
                    color = Color.White,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
