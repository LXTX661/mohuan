package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.CategoryUtil
import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 衣橱页：左侧竖向分类栏 + 右侧衣物网格
 * 需求5：分类左侧竖向排列，更直观
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WardrobeScreen(
    vm: MainViewModel,
    onAdd: () -> Unit,
    onLogin: () -> Unit,
    isLoggedIn: Boolean,
    loginVerified: Boolean = true,
    onItemClick: (ClothingItem) -> Unit
) {
    val wardrobe by vm.wardrobe.collectAsState()
    val syncMessage by vm.syncMessage.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val inferredSeason by vm.inferredSeason.collectAsState()
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    // 选中分类后的季节筛选：默认 = 推断的当前季节（气温+日期+定位），可手动切换；null 表示「全部」
    var selectedSeason by remember { mutableStateOf<Season?>(null) }
    // 待删除的衣物（点击删除图标时先弹确认框，确认后才真正删除）
    var pendingDelete by remember { mutableStateOf<ClothingItem?>(null) }
    // 单件上传结果用 Toast 提示（短暂浮层，不打断操作）
    val ctx = androidx.compose.ui.platform.LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBeige)
    ) {
        // 顶部标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("我的衣橱", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("共 ${wardrobe.size} 件衣物", fontSize = 13.sp, color = TextSecondary)
            }
            // 云同步登录按钮：未登录=灰色，已登录(经真实验证)=绿色，一眼区分
            // 仅当 loginVerified=true 时才以「已登录绿色」点亮，验证期间显示灰色过渡
            val loginColor = when {
                !loginVerified -> TextSecondary // 验证中/未验证：灰色
                isLoggedIn -> AccentSage          // 已登录且验证通过：绿色
                else -> TextSecondary             // 未登录：灰色
            }
            val loginBg = when {
                !loginVerified -> WarmCard
                isLoggedIn -> AccentSage.copy(alpha = 0.18f)
                else -> WarmCard
            }
            Box(
                modifier = Modifier
                    .background(loginBg, RoundedCornerShape(14.dp))
                    .clickable(onClick = onLogin)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (isLoggedIn) Icons.Filled.CloudDone else Icons.Filled.CloudUpload,
                        contentDescription = "云同步登录状态",
                        tint = loginColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isLoggedIn) "已登录" else "未登录",
                        color = loginColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = onAdd,
                modifier = Modifier.background(AccentOrange, RoundedCornerShape(14.dp))
            ) {
                Icon(Icons.Filled.Add, contentDescription = "添加衣物", tint = androidx.compose.ui.graphics.Color.White)
            }
        }

        // 登录状态 + 手动同步按钮
        if (isLoggedIn) {
            // 待上传数量：未上传(cloudId<=0) + 已修改待传(dirty) 的件数
            val pendingCount = wardrobe.count { it.cloudId <= 0 || it.dirty }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AccentSage, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        syncMessage ?: if (pendingCount > 0) "已登录，有 $pendingCount 件待上传（可单件点☁上传）" else "已登录，所有衣物已是最新",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 两个手动同步按钮
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { vm.pushLocalToCloud() },
                        enabled = !syncing && pendingCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(42.dp)
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.White)
                        } else {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (pendingCount > 0) "上传待传($pendingCount)" else "已全部上传", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Button(
                        onClick = { vm.pullCloudToLocal() },
                        enabled = !syncing,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(42.dp)
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.White)
                        } else {
                            Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("云端 → 本地", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val filtered = wardrobe.filter { item ->
            // 用「实际类别」（按 subtype 兜底：历史数据里鞋子可能被错归到上装/配饰）
            val catOk = selectedCategory == null || CategoryUtil.effectiveCategory(item) == selectedCategory
            // 仅当选中了具体分类时才按季节筛选（「全部」不筛季节，避免混淆）
            val seasonOk = selectedCategory == null || selectedSeason == null ||
                Season.matches(item.season, selectedSeason!!)
            catOk && seasonOk
        }

        if (wardrobe.isEmpty()) {
            // 空衣橱状态
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Checkroom, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("还没有衣物", color = TextSecondary, fontSize = 15.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onAdd,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Text("添加第一件衣物", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            // 主体：左侧分类栏 + 右侧内容
            Row(modifier = Modifier.fillMaxSize()) {
                // 左侧竖向分类栏
                Column(
                    modifier = Modifier
                        .width(92.dp)
                        .fillMaxHeight()
                        .background(WarmCard)
                        .padding(vertical = 8.dp)
                ) {
                    CategorySideItem(
                        label = "全部",
                        count = wardrobe.size,
                        icon = Icons.Filled.Apps,
                        selected = selectedCategory == null
                    ) {
                        selectedCategory = null
                        selectedSeason = null
                    }

                    ClothingCategory.entries.forEach { cat ->
                        val count = wardrobe.count { CategoryUtil.effectiveCategory(it) == cat.label }
                        CategorySideItem(
                            label = cat.label,
                            count = count,
                            icon = categoryIcon(cat),
                            selected = selectedCategory == cat.label
                        ) {
                            selectedCategory = cat.label
                            // 打开分类时自动定位到「推断的当前季节」（气温+日期+定位）
                            selectedSeason = inferredSeason
                        }
                    }
                }

                Spacer(Modifier.width(1.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(DividerColor)
                )

                // 右侧：季节筛选条（选中具体分类时显示）+ 衣物网格
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    // 选中分类后：季节筛选条（自动定位到推断的当前季节，可手动切换）
                    if (selectedCategory != null) {
                        val seasons = listOf<Season?>(null, Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            seasons.forEach { s ->
                                val selected = selectedSeason == s
                                val label = s?.label ?: "全部"
                                // 推断的当前季节加个小标记（春·今 等）
                                val isCurrent = s != null && s == inferredSeason
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(
                                            if (selected) AccentTerracotta else WarmCard,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { selectedSeason = s }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (isCurrent) "${label.removeSuffix("季")}·今" else label,
                                        fontSize = 11.sp,
                                        color = if (selected) androidx.compose.ui.graphics.Color.White else TextSecondary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                if (selectedCategory != null && selectedSeason != null)
                                    "该分类下「${selectedSeason!!.label}」暂无衣物"
                                else "该分类暂无衣物",
                                color = TextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id }) { item ->
                                WardrobeItemCard(
                                    item,
                                    onClick = { onItemClick(item) },
                                    onDelete = { pendingDelete = item },
                                    onUpload = {
                                        vm.pushSingleItem(item) { _, msg ->
                                            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 删除确认对话框
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("确认删除") },
            text = {
                Text("确定要删除「${target.category} · ${target.season} · ${target.color}」这件衣物吗？删除后将无法恢复。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteItem(target)
                        pendingDelete = null
                    }
                ) {
                    Text("删除", color = AccentTerracotta, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = TextSecondary)
                }
            },
            containerColor = WarmCard,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

/** 分类对应的图标 */
private fun categoryIcon(cat: ClothingCategory) = when (cat) {
    ClothingCategory.TOP -> Icons.Filled.Checkroom
    ClothingCategory.OUTERWEAR -> Icons.Filled.Checkroom
    ClothingCategory.BOTTOM -> Icons.Filled.Checkroom
    ClothingCategory.DRESS -> Icons.Filled.Checkroom
    ClothingCategory.SHOES -> Icons.Filled.DirectionsWalk
    ClothingCategory.ACCESSORY -> Icons.Filled.Watch
}

@Composable
private fun CategorySideItem(
    label: String,
    count: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .background(
                if (selected) AccentTerracotta.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) AccentTerracotta else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            color = if (selected) AccentTerracotta else TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
        Text(
            "$count",
            color = if (selected) AccentTerracotta.copy(alpha = 0.8f) else TextSecondary,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun WardrobeItemCard(
    item: ClothingItem,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onUpload: (() -> Unit)? = null
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Column {
            // 照片 + 右上角云端同步标识
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(WarmBeige)
            ) {
                AsyncImage(
                    model = item.photoPath,
                    contentDescription = item.category,
                    modifier = Modifier.fillMaxSize()
                )
                // 云端同步状态小标识：已上传=云(绿)；未上传=未(黑)；已上传但修改未上传=待传(橙)
                // 精简为一个小圆角图标角标（去文字、缩小尺寸），显得精致
                val synced = item.cloudId > 0
                val pendingUpload = synced && item.dirty
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .background(
                            when {
                                pendingUpload -> AccentOrange.copy(alpha = 0.92f)
                                synced -> AccentSage.copy(alpha = 0.92f)
                                else -> androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.42f)
                            },
                            RoundedCornerShape(50)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        when {
                            pendingUpload -> Icons.Filled.Sync
                            synced -> Icons.Filled.CloudDone
                            else -> Icons.Filled.CloudOff
                        },
                        contentDescription = when {
                            pendingUpload -> "已修改，待上传云端"
                            synced -> "已上传云端"
                            else -> "未上传云端"
                        },
                        tint = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
                // 「暂不推荐（歇一歇）」角标：左下角小标签，提示这件衣物不参与推荐
                if (item.excluded) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(5.dp)
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text("歇一歇", fontSize = 9.sp, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (item.subtype.isNotBlank() && item.subtype != "未细分") "${item.subtype} · ${item.category}" else item.category,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text("${item.season} · ${item.color}", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                }
                // 单件上传按钮：未上传 或 已修改待上传 时显示
                if (onUpload != null && (item.cloudId <= 0 || item.dirty)) {
                    IconButton(onClick = onUpload, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Filled.CloudUpload,
                            contentDescription = if (item.cloudId <= 0) "上传这件到云端" else "上传修改到云端",
                            tint = AccentSage,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = "删除", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
