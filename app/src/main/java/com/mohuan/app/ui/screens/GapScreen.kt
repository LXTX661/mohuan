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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mohuan.app.data.Season
import com.mohuan.app.gap.GapSuggestion
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GapScreen(
    vm: MainViewModel,
    onOpenModelSettings: () -> Unit = {},
    onOpenWishList: () -> Unit = {},
    onOpenTravelPlan: () -> Unit = {},
    onOpenIdleStats: () -> Unit = {},
    onOpenProfile: () -> Unit = {}
) {
    val gap by vm.gap.collectAsState()
    val season by vm.currentSeason.collectAsState()
    val wardrobe by vm.wardrobe.collectAsState()
    val hasModelPhoto by vm.hasModelPhoto.collectAsState()
    val wishList by vm.wishList.collectAsState()
    val wearRecords by vm.wearRecords.collectAsState()
    val diagnosis by vm.diagnosis.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBeige),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 顶部标题
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("衣橱缺口", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("看看还缺什么，聪明买买买", fontSize = 13.sp, color = TextSecondary)
                }
            }
        }

        // 概览卡片
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = WarmCard),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(AccentOrange.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(season.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AccentOrange)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("当前季节", fontSize = 12.sp, color = TextSecondary)
                            Text(
                                "当季 ${gap?.seasonItemCount ?: 0} 件 · 全部 ${wardrobe.size} 件",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        gap?.summary ?: "分析中…",
                        fontSize = 14.sp,
                        color = TextPrimary,
                        lineHeight = 20.sp
                    )
                }
            }
        }

        // 功能入口区：出行规划 / 计划购买清单 / 闲置率统计
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GapQuickEntry(
                    icon = Icons.Filled.Luggage,
                    title = "出行规划",
                    subtitle = "按目的地天气",
                    onClick = onOpenTravelPlan,
                    modifier = Modifier.weight(1f)
                )
                GapQuickEntry(
                    icon = Icons.Filled.ShoppingBag,
                    title = "计划购买清单",
                    subtitle = "${wishList.count { !it.purchased }} 件待买",
                    onClick = onOpenWishList,
                    modifier = Modifier.weight(1f)
                )
                GapQuickEntry(
                    icon = Icons.Filled.ShoppingCartCheckout,
                    title = "闲置率统计",
                    subtitle = "已记 ${wearRecords.size} 次",
                    onClick = onOpenIdleStats,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 个人形象诊断入口
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clickable(onClick = onOpenProfile),
                colors = CardDefaults.cardColors(containerColor = WarmCard),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(AccentSage.copy(alpha = 0.15f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AccentSage, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("个人形象诊断", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        Text(
                            when {
                                diagnosis.any -> listOfNotNull(
                                    diagnosis.seasonType.takeIf { it.isNotBlank() }?.let { "季型" },
                                    diagnosis.bodyType.takeIf { it.isNotBlank() }?.let { "体型" },
                                    diagnosis.faceShape.takeIf { it.isNotBlank() }?.let { "脸型" }
                                ).joinToString(" · ") + " 已诊断"
                                else -> "色彩季型 · 体型 · 脸型，让推荐更合你"
                            },
                            fontSize = 11.sp, color = TextSecondary, maxLines = 1
                        )
                    }
                    Text("去诊断", fontSize = 11.sp, color = AccentTerracotta)
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // 模特底图入口（低频功能，放在缺口页不抢眼的位置）
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clickable(onClick = onOpenModelSettings),
                colors = CardDefaults.cardColors(containerColor = WarmCard),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Checkroom, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (hasModelPhoto) "模特底图 · 已设置" else "模特底图 · 设置全身照",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = TextPrimary
                        )
                        Text(
                            "用于「模特试穿」，点这里设置/更换（低频功能，放这里）",
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // 现有衣物分布
        if (gap != null && gap!!.stats.isNotEmpty()) {
            item {
                Text(
                    "现有衣物分布",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val maxCount = gap!!.stats.values.maxOrNull() ?: 1
                        gap!!.stats.forEach { (cat, count) ->
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(cat, color = TextPrimary, fontSize = 14.sp)
                                    Text("$count 件", color = TextSecondary, fontSize = 13.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .background(DividerColor, RoundedCornerShape(4.dp))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(if (maxCount > 0) count.toFloat() / maxCount else 0f)
                                            .height(8.dp)
                                            .background(
                                                Brush.horizontalGradient(listOf(AccentTerracotta, AccentSage)),
                                                RoundedCornerShape(4.dp)
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 缺口建议
        if (gap != null && gap!!.missingItems.isNotEmpty()) {
            item {
                Text(
                    "建议补充",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
            items(gap!!.missingItems) { suggestion ->
                GapSuggestionCard(suggestion)
            }
        } else if (gap != null && gap!!.missingItems.isEmpty() && wardrobe.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = WarmCard),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("衣橱配置完整，暂无缺口", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

/** 缺口页快捷入口卡片（出行规划 / 计划购买清单 / 闲置率统计） */
@Composable
private fun GapQuickEntry(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(4.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary, maxLines = 1)
            Text(subtitle, fontSize = 10.sp, color = TextSecondary, maxLines = 1)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GapSuggestionCard(suggestion: GapSuggestion) {
    val priorityColor = when (suggestion.priority) {
        1 -> DangerRed
        2 -> WarningAmber
        else -> SuccessGreen
    }
    val priorityLabel = when (suggestion.priority) {
        1 -> "高优先"
        2 -> "中优先"
        else -> "低优先"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(priorityColor.copy(alpha = 0.13f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(priorityLabel, color = priorityColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("${suggestion.category} · ${suggestion.season}", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Spacer(Modifier.height(3.dp))
                Text(suggestion.reason, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)

                // 建议补充的单品类型
                if (suggestion.items.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Text("建议单品", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 1.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            suggestion.items.forEach { it ->
                                Box(
                                    modifier = Modifier
                                        .background(AccentTerracotta.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(it, fontSize = 11.sp, color = AccentTerracotta)
                                }
                            }
                        }
                    }
                }
                // 建议颜色
                if (suggestion.colors.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("建议颜色", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            suggestion.colors.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .background(AccentSage.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(c, fontSize = 11.sp, color = AccentSage)
                                }
                            }
                        }
                    }
                }
                // 建议风格
                if (suggestion.styles.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("建议风格", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            suggestion.styles.forEach { s ->
                                Box(
                                    modifier = Modifier
                                        .background(AccentOrange.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(s, fontSize = 11.sp, color = AccentOrange)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
