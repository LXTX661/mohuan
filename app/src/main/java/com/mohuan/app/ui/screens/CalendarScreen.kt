package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 穿着日历：月视图。有穿着记录的日期打角标，点某天展开当天穿的搭配（衣物缩略图）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(vm: MainViewModel, onBack: () -> Unit) {
    val records by vm.wearRecords.collectAsState()
    val wardrobe by vm.wardrobe.collectAsState()

    // 当前显示的月份（默认本月）
    val cal = remember { Calendar.getInstance() }
    var year by remember { mutableStateOf(cal.get(Calendar.YEAR)) }
    var month by remember { mutableStateOf(cal.get(Calendar.MONTH)) } // 0-11
    var selectedDate by remember { mutableStateOf<String?>(null) }

    // 记录按日期分组
    val byDate = remember(records) {
        val map = mutableMapOf<String, List<OutfitRecord>>()
        records.forEach { r -> map[r.date] = (map[r.date] ?: emptyList()) + r }
        map
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBeige),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // 顶部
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
                    Text("穿着日历", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("看看哪天穿了什么", fontSize = 12.sp, color = TextSecondary)
                }
            }
        }

        // 月份切换 + 本月统计
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = WarmCard),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (month == 0) { month = 11; year -= 1 } else month -= 1
                            selectedDate = null
                        }) { Icon(Icons.Filled.ChevronLeft, contentDescription = "上个月", tint = TextPrimary) }
                        Text(
                            "${year}年${month + 1}月",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        IconButton(onClick = {
                            if (month == 11) { month = 0; year += 1 } else month += 1
                            selectedDate = null
                        }) { Icon(Icons.Filled.ChevronRight, contentDescription = "下个月", tint = TextPrimary) }
                    }
                    // 本月统计
                    val prefix = "%04d-%02d".format(year, month + 1)
                    val monthRecs = byDate.filterKeys { it.startsWith(prefix) }
                    val monthDays = monthRecs.keys.size
                    val monthCount = monthRecs.values.sumOf { it.size }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        CalendarStat("本月穿着天数", "$monthDays 天")
                        CalendarStat("本月记录次数", "$monthCount 次")
                    }
                }
            }
        }

        // 星期表头
        item {
            Row(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                    Text(
                        d, fontSize = 12.sp, color = TextSecondary,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        // 日历网格
        item {
            val firstDay = Calendar.getInstance().apply {
                set(year, month, 1)
                // 周一作为一周第一天
                val dow = get(Calendar.DAY_OF_WEEK)
                add(Calendar.DAY_OF_MONTH, -((dow + 5) % 7))
            }
            val daysInMonth = Calendar.getInstance().apply { set(year, month, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            // 生成 6 行（最多 42 格）
            val cells = mutableListOf<Pair<String, Boolean>>() // (date, 是否本月)
            val tmp = firstDay.clone() as Calendar
            for (i in 0 until 42) {
                val dateStr = fmt.format(tmp.time)
                val inMonth = tmp.get(Calendar.MONTH) == month
                cells.add(dateStr to inMonth)
                tmp.add(Calendar.DAY_OF_MONTH, 1)
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                cells.chunked(7).forEach { week ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        week.forEach { (dateStr, inMonth) ->
                            val recs = byDate[dateStr].orEmpty()
                            val hasRec = recs.isNotEmpty()
                            val isSelected = selectedDate == dateStr
                            val day = dateStr.substring(8).toInt()
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 3.dp)
                                    .then(
                                        Modifier
                                            .background(
                                                when {
                                                    isSelected -> AccentTerracotta
                                                    hasRec -> AccentSage.copy(alpha = 0.16f)
                                                    else -> Color.Transparent
                                                },
                                                RoundedCornerShape(10.dp)
                                            )
                                    )
                                    .then(
                                        if (hasRec && !isSelected) Modifier.border(1.dp, AccentSage.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        else Modifier
                                    )
                                    .clickable(enabled = inMonth) { selectedDate = dateStr },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "$day",
                                    fontSize = 13.sp,
                                    color = when {
                                        isSelected -> Color.White
                                        !inMonth -> TextSecondary.copy(alpha = 0.4f)
                                        hasRec -> AccentSage
                                        else -> TextPrimary
                                    },
                                    fontWeight = if (hasRec) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                                if (hasRec && inMonth) {
                                    Text("●", fontSize = 6.sp, color = if (isSelected) Color.White else AccentSage)
                                } else {
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 选中日期的搭配详情
        val sel = selectedDate
        if (sel != null) {
            val recs = byDate[sel].orEmpty()
            item {
                Text(
                    "$sel · " + if (recs.isEmpty()) "没有穿着记录" else "穿了 ${recs.size} 次",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
            }
            if (recs.isEmpty()) {
                item {
                    Text(
                        "在「穿搭」页的搭配卡片上点「今天穿这套」，那天就会出现在日历上。",
                        fontSize = 12.sp, color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
            recs.forEach { rec ->
                item {
                    val items = rec.idList().mapNotNull { id -> wardrobe.firstOrNull { it.id == id } }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = WarmCard),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                rec.outfitName.ifBlank { "这一套搭配" },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(8.dp))
                            if (items.isEmpty()) {
                                Text("这套衣物已不在衣橱里", fontSize = 11.sp, color = TextSecondary)
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items.take(6).forEach { it ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(0.85f)
                                                .background(WarmBeige, RoundedCornerShape(8.dp))
                                        ) {
                                            coil.compose.AsyncImage(
                                                model = it.photoPath,
                                                contentDescription = it.category,
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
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
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun CalendarStat(label: String, value: String) {
    Column {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = AccentSage)
        Text(label, fontSize = 11.sp, color = TextSecondary)
    }
}
