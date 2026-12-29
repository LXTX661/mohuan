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
import com.mohuan.app.data.WishItem
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 计划购买清单页：截图试同款/试穿后「加入清单」的单品。
 * 展示衣物截图 + 试穿图 + 备注（哪里看到的），支持编辑备注、标记已购、删除。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishListScreen(vm: MainViewModel, onBack: () -> Unit) {
    val wishList by vm.wishList.collectAsState()
    var editing by remember { mutableStateOf<WishItem?>(null) }
    var editNote by remember { mutableStateOf("") }
    var viewerPath by remember { mutableStateOf<String?>(null) }

    viewerPath?.let { p ->
        FullScreenImageViewer(path = p, onDismiss = { viewerPath = null })
    }

    if (editing != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("编辑备注") },
            text = {
                OutlinedTextField(
                    value = editNote,
                    onValueChange = { editNote = it },
                    label = { Text("在哪看到的 / 店铺 / 网址 / 线下门店") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cur = editing
                    if (cur != null) vm.updateWishItem(cur.copy(note = editNote))
                    editing = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("计划购买清单", fontWeight = FontWeight.Bold)
                        Text("${wishList.size} 件 · 想买但还没买的衣物", fontSize = 11.sp, color = TextSecondary)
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
        if (wishList.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.ShoppingBag, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text("还没有想买的衣物", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "在「穿搭 → 选一件衣服来搭配 → 截图试同款」里试穿后，点击「加入计划购买清单」就会出现在这里",
                    fontSize = 13.sp, color = TextSecondary, lineHeight = 19.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(wishList, key = { it.id }) { w ->
                    WishCard(
                        item = w,
                        onViewPhoto = { if (w.photoPath.isNotBlank()) viewerPath = w.photoPath },
                        onViewTryOn = { if (w.tryOnPath.isNotBlank()) viewerPath = w.tryOnPath },
                        onTogglePurchased = { vm.updateWishItem(w.copy(purchased = !w.purchased)) },
                        onEditNote = {
                            editing = w
                            editNote = w.note
                        },
                        onDelete = { vm.deleteWishItem(w) }
                    )
                }
            }
        }
    }
}

@Composable
private fun WishCard(
    item: WishItem,
    onViewPhoto: () -> Unit,
    onViewTryOn: () -> Unit,
    onTogglePurchased: () -> Unit,
    onEditNote: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name.ifBlank { item.category.ifBlank { "未命名单品" } },
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (item.purchased) TextSecondary else TextPrimary
                    )
                    Text(
                        listOf(item.category, item.subtype, item.color).filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                if (item.purchased) {
                    Box(
                        modifier = Modifier
                            .background(AccentSage.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("已购买", fontSize = 11.sp, color = AccentSage, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // 衣物截图
                if (item.photoPath.isNotBlank()) {
                    Column(Modifier.weight(1f)) {
                        AsyncImage(
                            model = item.photoPath,
                            contentDescription = "衣物截图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(WarmBeige, RoundedCornerShape(12.dp))
                                .clickable(onClick = onViewPhoto)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("衣物截图", fontSize = 11.sp, color = TextSecondary)
                    }
                }
                // 试穿图
                if (item.tryOnPath.isNotBlank()) {
                    Column(Modifier.weight(1f)) {
                        AsyncImage(
                            model = item.tryOnPath,
                            contentDescription = "试穿图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(WarmBeige, RoundedCornerShape(12.dp))
                                .clickable(onClick = onViewTryOn)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("我的试穿图", fontSize = 11.sp, color = TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                if (item.note.isBlank()) "备注：还没写在哪看到的（点编辑备注补充）" else "备注：${item.note}",
                fontSize = 12.sp,
                color = if (item.note.isBlank()) TextSecondary else TextPrimary,
                lineHeight = 18.sp
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onEditNote,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentTerracotta)
                    Spacer(Modifier.width(2.dp))
                    Text("写备注", fontSize = 12.sp, color = AccentTerracotta)
                }
                TextButton(
                    onClick = onTogglePurchased,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.ShoppingCartCheckout, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentSage)
                    Spacer(Modifier.width(2.dp))
                    Text(if (item.purchased) "取消已购" else "标记已购", fontSize = 12.sp, color = AccentSage)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = DangerRed)
                    Spacer(Modifier.width(2.dp))
                    Text("删除", fontSize = 12.sp, color = DangerRed)
                }
            }
        }
    }
}
