package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mohuan.app.data.Season
import com.mohuan.app.gap.GapSuggestion
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GapScreen(vm: MainViewModel) {
    val gap by vm.gap.collectAsState()
    val season by vm.currentSeason.collectAsState()
    val wardrobe by vm.wardrobe.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("衣橱缺口", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmBeige)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AccentSage.copy(alpha = 0.15f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("当前季节：${season.label}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "衣橱共 ${wardrobe.size} 件衣物，${gap?.summary ?: "分析中…"}",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // 现有衣物统计
            if (gap != null && gap!!.stats.isNotEmpty()) {
                item {
                    Text("现有衣物分布", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmCard),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            gap!!.stats.forEach { (cat, count) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(cat, color = TextPrimary)
                                    Text("$count 件", color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // 缺口建议
            if (gap != null && gap!!.missingItems.isNotEmpty()) {
                item {
                    Text("建议补充", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(gap!!.missingItems) { suggestion ->
                    GapSuggestionCard(suggestion)
                }
            } else if (gap != null && gap!!.missingItems.isEmpty() && wardrobe.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmCard),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AccentSage, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("衣橱配置完整，暂无缺口", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun GapSuggestionCard(suggestion: GapSuggestion) {
    val priorityColor = when (suggestion.priority) {
        1 -> Color(0xFFD9534F)
        2 -> Color(0xFFE8A23C)
        else -> AccentSage
    }
    val priorityLabel = when (suggestion.priority) {
        1 -> "高优先"
        2 -> "中优先"
        else -> "低优先"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(priorityColor.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(priorityLabel, color = priorityColor, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${suggestion.category} · ${suggestion.season}", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(suggestion.reason, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
