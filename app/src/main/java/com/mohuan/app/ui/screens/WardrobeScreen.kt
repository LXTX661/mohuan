package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的衣橱", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmBeige),
                actions = {
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Filled.Add, contentDescription = "添加衣物", tint = AccentTerracotta)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // 类别筛选
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("全部(${wardrobe.size})") }
                )
                ClothingCategory.entries.forEach { cat ->
                    val count = wardrobe.count { it.category == cat.label }
                    FilterChip(
                        selected = selectedCategory == cat.label,
                        onClick = { selectedCategory = cat.label },
                        label = { Text("${cat.label}($count)") }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            val filtered = if (selectedCategory == null) wardrobe
            else wardrobe.filter { it.category == selectedCategory }

            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Checkroom, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("还没有衣物", color = TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta)) {
                            Text("添加第一件衣物")
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        WardrobeItemCard(item, onDelete = { vm.deleteItem(item) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WardrobeItemCard(item: ClothingItem, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(12.dp),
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
            Column(modifier = Modifier.padding(6.dp)) {
                Text(item.category, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text("${item.season} · ${item.color}", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                if (item.isWarm) {
                    Text("保暖", style = MaterialTheme.typography.labelSmall, color = AccentTerracotta)
                }
            }
        }
    }
}
