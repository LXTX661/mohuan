package com.mohuan.app.weather

/**
 * 逐小时天气数据（用于降水时间线）
 */
data class HourlyWeather(
    val time: String,          // 小时标签，如 "08时" / "14时"
    val weatherCode: Int,      // WMO 天气代码
    val precipProb: Int,       // 降水概率 %
    val precipitation: Double  // 降水量 mm
) {
    val condition: WeatherCondition
        get() = WeatherCondition.fromCode(weatherCode)
    val hasPrecip: Boolean
        get() = condition.isRainy || condition.isSnowy || condition == WeatherCondition.FOG ||
            precipProb >= 30 || precipitation > 0.0
}

/**
 * 降水/异常天气时间段（用于时间线展示）
 */
data class PrecipSegment(
    val startHour: Int,   // 起始小时 0-23
    val endHour: Int,     // 结束小时 0-23
    val maxProb: Int,     // 该时段最大降水概率
    val condition: WeatherCondition
)

/**
 * 天气数据模型
 */
data class WeatherInfo(
    val cityName: String = "",
    val temperature: Double = 0.0,        // 实时温度 ℃
    val feelsLike: Double = 0.0,          // 体感温度
    val tempMin: Double = 0.0,            // 今日最低
    val tempMax: Double = 0.0,            // 今日最高
    val humidity: Int = 0,                // 湿度 %
    val windSpeed: Double = 0.0,          // 风速 km/h
    val weatherCode: Int = 0,             // WMO 天气代码
    val weatherDesc: String = "",         // 天气描述（中文）
    val precipProbability: Int = 0,       // 降水概率 %
    val isDay: Boolean = true,
    val hourly: List<HourlyWeather> = emptyList(),  // 今日逐小时数据（含降水信息）
    val precipSegments: List<PrecipSegment> = emptyList()  // 降水/异常天气时间段
) {
    val condition: WeatherCondition
        get() = WeatherCondition.fromCode(weatherCode)

    /** 是否有降水/异常天气时间段需要展示时间线 */
    val hasPrecipTimeline: Boolean
        get() = precipSegments.isNotEmpty()
}

/**
 * 天气状况分类（WMO 代码映射）
 */
enum class WeatherCondition(val label: String) {
    CLEAR("晴"),
    PARTLY_CLOUDY("多云"),
    CLOUDY("阴"),
    FOG("雾"),
    DRIZZLE("小雨"),
    RAIN("雨"),
    HEAVY_RAIN("大雨"),
    SNOW("雪"),
    HEAVY_SNOW("大雪"),
    THUNDERSTORM("雷雨"),
    UNKNOWN("未知");

    val isRainy: Boolean
        get() = this in setOf(DRIZZLE, RAIN, HEAVY_RAIN, THUNDERSTORM)

    val isSnowy: Boolean
        get() = this in setOf(SNOW, HEAVY_SNOW)

    companion object {
        fun fromCode(code: Int): WeatherCondition = when (code) {
            0 -> CLEAR
            1 -> PARTLY_CLOUDY
            2 -> PARTLY_CLOUDY
            3 -> CLOUDY
            45, 48 -> FOG
            51, 53, 55, 56, 57 -> DRIZZLE
            61, 63, 66, 67 -> RAIN
            65, 80, 81, 82 -> HEAVY_RAIN
            71, 73, 75, 77 -> SNOW
            85, 86 -> HEAVY_SNOW
            95, 96, 99 -> THUNDERSTORM
            else -> UNKNOWN
        }
    }
}
