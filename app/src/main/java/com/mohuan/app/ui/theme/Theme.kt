package com.mohuan.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = AccentTerracotta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF5E0D6),
    secondary = AccentSage,
    background = WarmBeige,
    surface = WarmCard,
    onBackground = TextPrimary,
    onSurface = TextPrimary
)

@Composable
fun MohuanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = androidx.compose.material3.Typography(),
        content = content
    )
}
