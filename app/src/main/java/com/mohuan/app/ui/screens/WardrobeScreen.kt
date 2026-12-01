package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WardrobeScreen(vm: MainViewModel, onAdd: () -> Unit) {
    val wardrobe by vm.wardrobe.collectAsState()
    var selectedCategory by remember { mutableStateOf<String?>(null) }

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
            IconButton(
                onClick = onAdd,
                modifier = Modifier.background(AccentOrange, RoundedCornerShape(14.dp))
            ) {
                Icon(Icons.Filled.Add, contentDescription = "添加衣物", tint = androidx.compose.ui.graphics.Color.White)
            }
        }

        // 分类 Tab
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CategoryChip("全部", wardrobe.size, selectedCategory == null) { selectedCategory = null }
            ClothingCategory.entries.forEach { cat ->
                val count = wardrobe.count { it.category == cat.label }
                CategoryChip(cat.label, count, selectedCategory == cat.label) { selectedCategory = cat.label }
            }
        }

        Spacer(Modifier.height(12.dp))

        val filtered = if (selectedCategory == null) wardrobe
        else wardrobe.filter { it.category == selectedCategory }

        if (filtered.isEmpty()) {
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
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    WardrobeItemCard(item, onDelete = { vm.deleteItem(item) })
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                if (selected) AccentTerracotta else WarmCard,
                RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = if (selected) androidx.compose.ui.graphics.Color.White else TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "$count",
                color = if (selected) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f) else TextSecondary,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun WardrobeItemCard(item: ClothingItem, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            AsyncImage(
                model = item.photoPath,
                contentDescription = item.category,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(WarmBeige)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.category, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("${item.season} · ${item.color}", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = "删除", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
