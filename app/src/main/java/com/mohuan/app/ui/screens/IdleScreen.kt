package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 闲置率统计页：根据「今天穿这套」的穿着记录，统计哪些衣物从没穿过 / 很久没穿。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdleScreen(vm: MainViewModel, onBack: () -> Unit, onOpenCalendar: () -> Unit = {}) {
    val wardrobe by vm.wardrobe.collectAsState()
    val records by vm.wearRecords.collectAsState()
    var showAllRecords by remember { mutableStateOf(false) }

    val total = wardrobe.size
    val wornIds = remember(records) {
        records.flatMap { it.idList() }.toSet()
    }
    val wornCount = wardrobe.count { it.id in wornIds }
    val neverWorn = wardrobe.filter { it.id !in wornIds }
    // 「很久没穿」：超过 30 天没穿的（按最近穿着日期算）
    val now = System.currentTimeMillis()
    val longIdle = wardrobe.filter { it.id in wornIds }.mapNotNull { item ->
        val last = vm.lastWornDate(item.id, records) ?: return@mapNotNull null
        val days = daysBetween(last, now)
        if (days >= 30) item to days else null
    }.sortedByDescending { it.second }
    val idleRate = if (total > 0) neverWorn.size * 100 / total else 0
    /** 穿着率：穿过（至少一次）的衣物占比，与闲置率互补（穿着率 + 闲置率 = 100%） */
    val wearRate = if (total > 0) wornCount * 100 / total else 0
    /** 每件衣物的穿着次数（用于穿着率排行） */
    val wearCounts = remember(records) {
        val map = mutableMapOf<Long, Int>()
        records.forEach { rec -> rec.idList().forEach { id -> map[id] = (map[id] ?: 0) + 1 } }
        map
    }
    // 穿着率排行：穿得多的在前（只列穿过的）
    val mostWorn = wardrobe.filter { (wearCounts[it.id] ?: 0) > 0 }
        .sortedByDescending { wearCounts[it.id] ?: 0 }
        .take(8)

    // ===== 单次穿着成本（cost-per-wear）：只统计填了价格的衣物 =====
    fun cpw(item: ClothingItem): Double? = vm.costPerWear(item, records)
    val pricedItems = wardrobe.filter { it.price > 0 }
    val pricedWithWear = pricedItems.filter { (wearCounts[it.id] ?: 0) > 0 }
    val totalPrice = pricedItems.sumOf { it.price }
    val totalWears = pricedWithWear.sumOf { (wearCounts[it.id] ?: 0).toDouble() }
    val avgCpw = if (totalWears > 0) totalPrice / totalWears else 0.0
    // 最划算：穿得多、单价低（这里按 cpw 升序）；至少穿过 1 次
    val bestValue = pricedWithWear.map { it to (cpw(it) ?: 0.0) }.sortedBy { it.second }.take(5)
    // 最不划算：单价高但穿得少（cpw 高），或买了没穿过
    val worstValue = pricedWithWear.map { it to (cpw(it) ?: 0.0) }.sortedByDescending { it.second }.take(5)
    val neverWornPriced = pricedItems.filter { (wearCounts[it.id] ?: 0) == 0 }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("穿着率与闲置率", fontWeight = FontWeight.Bold)
                        Text("根据你的穿着记录统计", fontSize = 11.sp, color = TextSecondary)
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
            // 概览卡片：穿着率（左）与闲置率（右）分开显示，两者互补 = 100%
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 左：穿着率
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${wearRate}%", fontSize = 38.sp, fontWeight = FontWeight.Bold, color = AccentSage)
                                Text("穿着率", fontSize = 13.sp, color = TextSecondary)
                                Text("$total 件里 ${wornCount} 件穿过", fontSize = 11.sp, color = TextPrimary)
                            }
                            // 中：分隔
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(58.dp)
                                    .background(DividerColor)
                            )
                            // 右：闲置率
                            Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                                Text("${idleRate}%", fontSize = 38.sp, fontWeight = FontWeight.Bold, color = AccentOrange)
                                Text("闲置率", fontSize = 13.sp, color = TextSecondary)
                                Text("$total 件里 ${neverWorn.size} 件从没穿过", fontSize = 11.sp, color = TextPrimary)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IdleMetric("穿过", "${wornCount} 件", AccentSage)
                            IdleMetric("从没穿", "${neverWorn.size} 件", AccentOrange)
                            IdleMetric("超30天没穿", "${longIdle.size} 件", AccentTerracotta)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (records.isEmpty()) "还没有穿着记录：在「穿搭」页的搭配卡片上点「今天穿这套」，就会自动记录。"
                            else "共 ${records.size} 次穿着记录，最近一次：${records.firstOrNull()?.date ?: "-"}",
                            fontSize = 11.sp, color = TextSecondary, lineHeight = 17.sp
                        )
                    }
                }
            }

            // ===== 穿着日历入口 =====
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCalendar),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(AccentTerracotta.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("穿着日历", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                            Text("看哪一天穿了哪套，点日期展开", fontSize = 11.sp, color = TextSecondary)
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // ===== 单次穿着成本（cost-per-wear） =====
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("💰 单次穿着成本（cost-per-wear）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "单次成本 ＝ 价格 ÷ 穿着次数（穿得越多，单次越便宜）",
                            fontSize = 11.sp, color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        if (pricedItems.isEmpty()) {
                            Text(
                                "还没有填价格的衣物。在衣橱里点开一件衣物 → 编辑 → 填「价格（元）」，这里就会自动算出每次穿它花多少钱。",
                                fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp
                            )
                        } else {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    if (avgCpw > 0) "¥%.1f".format(avgCpw) else "—",
                                    fontSize = 34.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("平均单次穿着成本", fontSize = 12.sp, color = TextSecondary)
                                    Text(
                                        "已填价格 ${pricedItems.size} 件 · 总价 ¥%.0f · 共穿 $totalWears 次".format(totalPrice),
                                        fontSize = 11.sp, color = TextPrimary
                                    )
                                }
                            }
                            if (neverWornPriced.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "⚠️ 有 ${neverWornPriced.size} 件填了价格却从没穿过（合计 ¥%.0f），不妨想想是不是该断舍离或多穿。".format(neverWornPriced.sumOf { it.price }),
                                    fontSize = 11.sp, color = AccentOrange, lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }
            }

            // 最划算 & 最不划算
            if (bestValue.isNotEmpty()) {
                item {
                    Text("🏆 穿得最划算（单次成本最低）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                }
                items(bestValue, key = { "cpw_best_${it.first.id}" }) { (item, c) ->
                    CostPerWearRow(item, c, (wearCounts[item.id] ?: 0), AccentSage)
                }
                item {
                    Text("💸 单次成本最高（穿得少/买得贵）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                }
                items(worstValue, key = { "cpw_worst_${it.first.id}" }) { (item, c) ->
                    CostPerWearRow(item, c, (wearCounts[item.id] ?: 0), AccentTerracotta)
                }
            }

            // 穿着率排行（穿过次数最多的衣物）
            if (mostWorn.isNotEmpty()) {
                item {
                    Text("🏅 穿着率排行 · 穿得最多的衣物", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                }
                items(mostWorn, key = { "worn_${it.id}" }) { item ->
                    val cnt = wearCounts[item.id] ?: 0
                    IdleItemRow(
                        item = item,
                        status = "$cnt 次",
                        lastDate = vm.lastWornDate(item.id, records) ?: "",
                        color = AccentSage
                    )
                }
            }

            // 从未穿过
            if (neverWorn.isNotEmpty()) {
                item {
                    Text("👕 从没穿过的衣物（${neverWorn.size} 件）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                }
                items(neverWorn, key = { "never_${it.id}" }) { item ->
                    IdleItemRow(item, "从没穿过", "—", AccentOrange)
                }
            }

            // 超过 30 天没穿
            if (longIdle.isNotEmpty()) {
                item {
                    Text("🕰 超过 30 天没穿的衣物（${longIdle.size} 件）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                }
                items(longIdle, key = { "idle_${it.first.id}" }) { (item, days) ->
                    IdleItemRow(item, "${days} 天没穿", vm.lastWornDate(item.id, records) ?: "", AccentTerracotta)
                }
            }

            if (total > 0 && neverWorn.isEmpty() && longIdle.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = WarmCard),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("衣橱里的衣物都在穿，没有闲置！", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }

            // 穿着记录列表
            if (records.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("📅 穿着记录", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showAllRecords = !showAllRecords }) {
                            Text(if (showAllRecords) "收起" else "查看全部 ${records.size} 条", fontSize = 12.sp)
                        }
                    }
                }
                items(if (showAllRecords) records else records.take(5), key = { "rec_${it.id}" }) { rec ->
                    WearRecordRow(rec, wardrobe, onDelete = { vm.deleteWearRecord(rec.id) })
                }
            }
        }
    }
}

@Composable
private fun IdleMetric(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 10.sp, color = TextSecondary)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun IdleItemRow(item: ClothingItem, status: String, lastDate: String, color: androidx.compose.ui.graphics.Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = item.photoPath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .background(WarmBeige, RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    listOf(item.category, item.subtype.ifBlank { "" }, item.color).filter { it.isNotBlank() }.joinToString(" · "),
                    fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary
                )
                Text(
                    if (lastDate.isNotBlank()) "最近穿：$lastDate" else "还没穿过",
                    fontSize = 11.sp, color = TextSecondary
                )
            }
            Box(
                modifier = Modifier
                    .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(status, fontSize = 11.sp, color = color, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun WearRecordRow(rec: OutfitRecord, wardrobe: List<ClothingItem>, onDelete: () -> Unit) {
    val ids = rec.idList()
    val names = ids.mapNotNull { id -> wardrobe.firstOrNull { it.id == id } }
        .joinToString("、") { it.subtype.ifBlank { it.category } }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.EventAvailable, contentDescription = null, tint = AccentSage, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    rec.date + if (rec.outfitName.isNotBlank()) " · ${rec.outfitName}" else "",
                    fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary
                )
                Text(names.ifBlank { "（衣物已删除）" }, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除记录", tint = TextSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** 计算两个 yyyy-MM-dd 之间相差的天数（以今天为准，时钟差按 24h 算） */
private fun daysBetween(dateStr: String, nowMs: Long): Int {
    return try {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val d = sdf.parse(dateStr) ?: return 0
        ((nowMs - d.time) / (24 * 3600 * 1000L)).toInt().coerceAtLeast(0)
    } catch (e: Exception) {
        0
    }
}


@Composable
private fun CostPerWearRow(item: ClothingItem, cost: Double, wears: Int, color: androidx.compose.ui.graphics.Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(WarmBeige, RoundedCornerShape(10.dp))
            ) {
                AsyncImage(
                    model = item.photoPath,
                    contentDescription = item.category,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${item.category} · ${item.color}${item.subtype}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    "价格 ¥%.0f · 已穿 %d 次".format(item.price, wears),
                    fontSize = 11.sp, color = TextSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("¥%.1f".format(cost), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = color)
                Text("每次", fontSize = 10.sp, color = TextSecondary)
            }
        }
    }
}
