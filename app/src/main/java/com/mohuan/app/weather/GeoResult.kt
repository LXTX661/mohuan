package com.mohuan.app.weather

/**
 * 城市定位结果
 */
data class GeoResult(
    val cityName: String,
    val latitude: Double,
    val longitude: Double,
    val province: String = ""   // 省份（用于区分同名城市，如"海口 海南"）
)
