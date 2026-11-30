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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import coil.compose.AsyncImage
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutfitScreen(vm: MainViewModel, onAdd: () -> Unit) {
    val weather by vm.weather.collectAsState()
    val recommendation by vm.recommendation.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val season by vm.currentSeason.collectAsState()
    var showCityDialog by remember { mutableStateOf(false) }

    if (showCityDialog) {
        CityInputDialog(
            onConfirm = { city ->
                showCityDialog = false
                vm.refreshByCity(city)
            },
            onDismiss = { showCityDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("魔换 · 今日穿搭", fontWeight = FontWeight.Bold) },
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
            // 天气卡片
            item {
                WeatherCard(weather, loading, error, vm, onSwitchCity = { showCityDialog = true })
            }

            // 季节选择
            item {
                SeasonSelector(season) { vm.setSeason(it) }
            }

            // 推荐结果
            if (recommendation != null) {
                item {
                    Text("为你推荐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (recommendation!!.outfits.isEmpty()) {
                    item {
                        EmptyWardrobeCard(onAdd)
                    }
                } else {
                    items(recommendation!!.outfits) { outfit ->
                        OutfitCard(outfit)
                    }
                }
                // 提示
                recommendation!!.tips.forEach { tip ->
                    item { TipRow(tip) }
                }
            } else if (!loading) {
                item {
                    EmptyWardrobeCard(onAdd)
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun WeatherCard(
    weather: com.mohuan.app.weather.WeatherInfo?,
    loading: Boolean,
    error: String?,
    vm: MainViewModel,
    onSwitchCity: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(GradientTop, GradientMid, GradientBottom)
                    )
                )
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.WbSunny, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (weather != null) "${weather.cityName} ${weather.weatherDesc}" else "天气信息",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (loading) {
                Spacer(Modifier.height(12.dp))
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
            } else if (weather != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "${weather.temperature.toInt()}℃",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "今日 ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃ · 湿度 ${weather.humidity}% · 降水概率 ${weather.precipProbability}%",
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.refreshWithAutoLocation() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("自动定位", color = AccentTerracotta)
                }
                Button(
                    onClick = { onSwitchCity() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.3f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("切换城市", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SeasonSelector(current: Season, onSelect: (Season) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Season.entries.forEach { s ->
                FilterChip(
                    selected = s == current,
                    onClick = { onSelect(s) },
                    label = { Text(s.label) }
                )
            }
        }
    }
}

@Composable
private fun OutfitCard(outfit: Outfit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(outfit.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(outfit.reason, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(Modifier.height(12.dp))

            // 衣物缩略图行
            if (outfit.items.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    outfit.items.forEach { item ->
                        ClothingThumb(item, Modifier.weight(1f))
                    }
                }
            } else {
                Text("暂无可用衣物", color = TextSecondary)
            }

            if (outfit.tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    outfit.tags.take(3).forEach { tag ->
                        AssistChip(onClick = {}, label = { Text(tag, style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
        }
    }
}

@Composable
fun ClothingThumb(item: ClothingItem, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = item.photoPath,
            contentDescription = item.category,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(WarmBeige, RoundedCornerShape(8.dp))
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
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = AccentSage.copy(alpha = 0.15f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = AccentSage, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tip, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
    }
}

@Composable
private fun EmptyWardrobeCard(onAdd: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WarmCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.Checkroom, contentDescription = null, tint = AccentTerracotta, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("衣橱还是空的", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("先拍照录入你的衣物，才能为你推荐穿搭", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("添加衣物")
            }
        }
    }
}

@Composable
private fun CityInputDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换城市") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("输入城市名，如 北京") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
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
