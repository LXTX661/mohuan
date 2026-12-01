package com.mohuan.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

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
            SeasonSelector(season) { vm.setSeason(it) }
        }

        if (recommendation != null && recommendation!!.outfits.isNotEmpty()) {
            item {
                SectionTitle("为你推荐 · 共 ${recommendation!!.outfits.size} 套")
            }
            items(recommendation!!.outfits) { outfit ->
                OutfitCard(outfit)
            }
            recommendation!!.tips.forEach { tip ->
                item { TipRow(tip) }
            }
        } else {
            item {
                EmptyWardrobeCard(onAdd, wardrobe.isEmpty())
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
private fun SeasonSelector(current: Season, onSelect: (Season) -> Unit) {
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Season.entries.forEach { s ->
                    val selected = s == current
                    Box(
                        modifier = Modifier
                            .background(
                                if (selected) AccentTerracotta else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(s) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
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

@Composable
private fun OutfitCard(outfit: Outfit) {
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
                    Text(outfit.reason, fontSize = 12.sp, color = TextSecondary, maxLines = 1)
                }
            }

            Spacer(Modifier.height(14.dp))

            if (outfit.items.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    outfit.items.take(4).forEach { item ->
                        ClothingThumb(item, Modifier.weight(1f))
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
private fun EmptyWardrobeCard(onAdd: () -> Unit, isReallyEmpty: Boolean) {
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
                if (isReallyEmpty) "衣橱还是空的" else "暂无推荐结果",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (isReallyEmpty) "先拍照录入衣物，再获取天气即可推荐穿搭" else "先获取天气，为你推荐穿搭",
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
