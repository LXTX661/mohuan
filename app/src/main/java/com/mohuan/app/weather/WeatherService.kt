package com.mohuan.app.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 天气服务：使用 Open-Meteo 免 Key 接口（主）+ 和风天气（备选，国内直连更稳）
 * 支持按经纬度查询实时天气与今日预报
 */
class WeatherService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * 按经纬度获取实时天气 + 今日预报（异步，跑在 IO 线程）
     */
    suspend fun getWeatherByLocation(lat: Double, lng: Double, cityName: String = ""): Result<WeatherInfo> =
        withContext(Dispatchers.IO) {
            // 主方案：Open-Meteo（免 Key）
            val openMeteo = tryGetOpenMeteo(lat, lng, cityName)
            if (openMeteo != null) return@withContext Result.success(openMeteo)

            // 备选方案：wttr.in（免 Key，国内直连可达，按城市名查）
            val wttr = tryGetWttrIn(cityName)
            if (wttr != null) return@withContext Result.success(wttr)

            Result.failure(IOException("天气服务暂不可用，请稍后重试或手动选择城市"))
        }

    /**
     * 获取未来多天逐日预报（用于「出行规划」）：返回每天的天气摘要。
     * Open-Meteo forecast_days 最多 16 天；超出范围时只返回能取到的部分。
     */
    suspend fun getDailyForecast(
        lat: Double,
        lng: Double,
        days: Int
    ): List<com.mohuan.app.travel.TravelDay> = withContext(Dispatchers.IO) {
        val n = days.coerceIn(1, 16)
        try {
            val url = buildString {
                append("https://api.open-meteo.com/v1/forecast?")
                append("latitude=$lat&longitude=$lng")
                append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                append("&timezone=auto")
                append("&forecast_days=$n")
            }
            val json = fetchJson(url) ?: return@withContext emptyList()
            val daily = json.optJSONObject("daily") ?: return@withContext emptyList()
            val times = daily.optJSONArray("time") ?: return@withContext emptyList()
            val codes = daily.optJSONArray("weather_code")
            val maxs = daily.optJSONArray("temperature_2m_max")
            val mins = daily.optJSONArray("temperature_2m_min")
            val probs = daily.optJSONArray("precipitation_probability_max")
            val list = mutableListOf<com.mohuan.app.travel.TravelDay>()
            for (i in 0 until times.length()) {
                list.add(
                    com.mohuan.app.travel.TravelDay(
                        date = times.optString(i, ""),
                        tempMin = mins?.optDouble(i, 0.0) ?: 0.0,
                        tempMax = maxs?.optDouble(i, 0.0) ?: 0.0,
                        weatherCode = codes?.optInt(i, 0) ?: 0,
                        precipProb = probs?.optInt(i, 0) ?: 0
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Open-Meteo 按经纬度获取天气
     */
    private fun tryGetOpenMeteo(lat: Double, lng: Double, cityName: String): WeatherInfo? {
        return try {
            val url = buildString {
                append("https://api.open-meteo.com/v1/forecast?")
                append("latitude=$lat&longitude=$lng")
                append("&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,precipitation")
                append("&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                append("&hourly=weather_code,precipitation_probability,precipitation")
                append("&timezone=auto")
                append("&forecast_days=1")
            }
            val json = fetchJson(url) ?: return null
            val current = json.optJSONObject("current") ?: return null
            val daily = json.optJSONObject("daily")

            val temp = current.optDouble("temperature_2m", 0.0)
            val feels = current.optDouble("apparent_temperature", temp)
            val humidity = current.optInt("relative_humidity_2m", 0)
            val code = current.optInt("weather_code", 0)
            val isDay = current.optInt("is_day", 1) == 1
            val wind = current.optDouble("wind_speed_10m", 0.0)
            val precip = current.optDouble("precipitation", 0.0)

            val maxArr = daily?.optJSONArray("temperature_2m_max")
            val minArr = daily?.optJSONArray("temperature_2m_min")
            val precipProbArr = daily?.optJSONArray("precipitation_probability_max")
            val tMax = maxArr?.optDouble(0) ?: temp
            val tMin = minArr?.optDouble(0) ?: temp
            val precipProb = precipProbArr?.optInt(0) ?: if (precip > 0) 60 else 0

            // 解析逐小时数据
            val hourlyList = parseHourly(json.optJSONObject("hourly"))
            val segments = computePrecipSegments(hourlyList)

            WeatherInfo(
                cityName = cityName,
                temperature = temp,
                feelsLike = feels,
                tempMin = tMin,
                tempMax = tMax,
                humidity = humidity,
                windSpeed = wind,
                weatherCode = code,
                weatherDesc = WeatherCondition.fromCode(code).label,
                precipProbability = precipProb,
                isDay = isDay,
                hourly = hourlyList,
                precipSegments = segments
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * wttr.in 备选天气源（免 Key，国内直连可达，支持中文城市名）
     * 返回实时天气 + 今日最低/最高温 + 逐小时降水数据。
     */
    private fun tryGetWttrIn(cityName: String): WeatherInfo? {
        return try {
            val city = if (cityName.isBlank()) "" else java.net.URLEncoder.encode(cityName, "UTF-8")
            val url = "https://wttr.in/$city?format=j1&lang=zh"
            val json = fetchJson(url) ?: return null
            val current = json.optJSONArray("current_condition")?.optJSONObject(0) ?: return null

            val temp = current.optDouble("temp_C", 0.0)
            val feels = current.optDouble("FeelsLikeC", temp)
            val humidity = current.optInt("humidity", 0)
            val wind = current.optDouble("windspeedKmph", 0.0)
            val code = wttrToWmo(current.optInt("weatherCode", 0))

            val today = json.optJSONArray("weather")?.optJSONObject(0)
            val tMin = today?.optDouble("mintempC", temp) ?: temp
            val tMax = today?.optDouble("maxtempC", temp) ?: temp

            // 逐小时数据（用于降水时间线）
            val hourly = parseWttrHourly(today)
            val segments = computePrecipSegments(hourly)

            val precipProb = segments.maxOfOrNull { it.maxProb } ?: 0

            WeatherInfo(
                cityName = cityName,
                temperature = temp,
                feelsLike = feels,
                tempMin = tMin,
                tempMax = tMax,
                humidity = humidity,
                windSpeed = wind,
                weatherCode = code,
                weatherDesc = WeatherCondition.fromCode(code).label,
                precipProbability = precipProb,
                isDay = true,
                hourly = hourly,
                precipSegments = segments
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 解析 wttr.in 逐小时数据 */
    private fun parseWttrHourly(today: JSONObject?): List<HourlyWeather> {
        if (today == null) return emptyList()
        val arr = today.optJSONArray("hourly") ?: return emptyList()
        val list = mutableListOf<HourlyWeather>()
        for (i in 0 until arr.length()) {
            val h = arr.optJSONObject(i) ?: continue
            val hour = h.optInt("time", -1)
            if (hour < 0 || hour > 23) continue
            val wcode = h.optInt("weatherCode", 0)
            val rainProb = h.optInt("chanceofrain", 0)
            val snowProb = h.optInt("chanceofsnow", 0)
            val precipMm = h.optDouble("precipMM", 0.0)
            val prob = maxOf(rainProb, snowProb)
            list.add(
                HourlyWeather(
                    time = "${hour}时",
                    weatherCode = wttrToWmo(wcode),
                    precipProb = prob,
                    precipitation = precipMm
                )
            )
        }
        return list
    }

    /** 把 wttr.in 的 WW 天气代码映射到 WMO 代码 */
    private fun wttrToWmo(wttrCode: Int): Int = when (wttrCode) {
        113 -> 0    // 晴
        116 -> 1    // 多云
        119 -> 3    // 阴
        122 -> 2    // 阴
        143, 248, 260 -> 45  // 雾
        176, 263, 266, 293, 296, 299, 302, 305, 308, 353, 356, 359 -> 61  // 小雨/雨
        314, 359 -> 63        // 中雨
        200, 386, 389, 392, 395 -> 95  // 雷雨
        179, 182, 185, 281, 284, 311, 323, 326, 329, 332, 335, 338, 350, 368, 371, 374, 377 -> 71  // 雪/雨夹雪
        else -> 0
    }

    /**
     * 按城市名搜索经纬度。
     * 优先使用内置中国城市表（快、准、离线可用，避免 Open-Meteo 对中国城市同名混淆），
     * 仅当本地表无匹配时才回退到 Open-Meteo Geocoding（并过滤出中国结果）。
     */
    suspend fun searchCity(name: String): List<GeoResult> = withContext(Dispatchers.IO) {
        val kw = name.trim()
        if (kw.isEmpty()) return@withContext emptyList()

        // 1. 优先本地城市表
        val local = CityDatabase.search(kw, limit = 8)
        if (local.isNotEmpty()) {
            return@withContext local.map {
                GeoResult(
                    cityName = it.fullName,
                    latitude = it.latitude,
                    longitude = it.longitude,
                    province = it.province
                )
            }
        }

        // 2. 回退到 Open-Meteo Geocoding（仅保留中国结果）
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            java.net.URLEncoder.encode(kw, "UTF-8") +
            "&count=20&language=zh&format=json"
        try {
            val json = fetchJson(url) ?: return@withContext emptyList()
            val arr = json.optJSONArray("results") ?: JSONArray()
            val list = mutableListOf<GeoResult>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                // 只保留中国大陆结果（country_code=CN），避免匹配到台湾/海外同名
                if (o.optString("country_code") != "CN") continue
                val nm = o.optString("name")
                val admin = o.optString("admin1")
                val country = o.optString("country")
                val full = listOf(nm, admin).filter { it.isNotBlank() }.joinToString(" ")
                list.add(
                    GeoResult(
                        cityName = full,
                        latitude = o.optDouble("latitude"),
                        longitude = o.optDouble("longitude"),
                        province = admin
                    )
                )
            }
            list.distinctBy { it.cityName }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 解析 Open-Meteo 逐小时数据，提取天气代码、降水概率、降水量
     */
    private fun parseHourly(hourly: JSONObject?): List<HourlyWeather> {
        if (hourly == null) return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val codes = hourly.optJSONArray("weather_code") ?: return emptyList()
        val probs = hourly.optJSONArray("precipitation_probability") ?: return emptyList()
        val precips = hourly.optJSONArray("precipitation") ?: return emptyList()

        val list = mutableListOf<HourlyWeather>()
        val n = minOf(times.length(), codes.length(), probs.length(), precips.length())
        for (i in 0 until n) {
            val timeStr = times.optString(i, "")
            val hourLabel = formatHour(timeStr)
            if (hourLabel == null) continue
            list.add(
                HourlyWeather(
                    time = hourLabel,
                    weatherCode = codes.optInt(i, 0),
                    precipProb = probs.optInt(i, 0),
                    precipitation = precips.optDouble(i, 0.0)
                )
            )
        }
        return list
    }

    /**
     * 从 ISO 时间字符串提取小时（如 "2026-12-01T08:00" -> "08时"），无法解析返回 null
     */
    private fun formatHour(isoTime: String): String? {
        // 形如 "2026-12-01T08:00"
        val idx = isoTime.indexOf('T')
        if (idx < 0) return null
        val hourPart = isoTime.substring(idx + 1, idx + 3)
        val hour = hourPart.toIntOrNull() ?: return null
        return "${hour}时"
    }

    /**
     * 计算降水/异常天气时间段：把连续的有降水的小时合并成「几点到几点」的片段
     */
    private fun computePrecipSegments(hourly: List<HourlyWeather>): List<PrecipSegment> {
        if (hourly.isEmpty()) return emptyList()
        val segments = mutableListOf<PrecipSegment>()
        var segStart: Int? = null
        var segEnd = 0
        var maxProb = 0
        var worstCondition = WeatherCondition.UNKNOWN

        fun flushSegment() {
            val s = segStart ?: return
            if (segEnd > s) {
                segments.add(
                    PrecipSegment(
                        startHour = s,
                        endHour = segEnd,
                        maxProb = maxProb,
                        condition = worstCondition
                    )
                )
            }
        }

        hourly.forEachIndexed { index, h ->
            val hour = h.time.removeSuffix("时").toIntOrNull() ?: return@forEachIndexed
            if (h.hasPrecip) {
                if (segStart == null) {
                    segStart = hour
                    segEnd = hour
                    maxProb = h.precipProb
                    worstCondition = h.condition
                } else {
                    // 连续判断：与前一个结束小时相邻则合并
                    if (hour - segEnd <= 2) {
                        segEnd = hour
                        if (h.precipProb > maxProb) maxProb = h.precipProb
                        if (h.condition != WeatherCondition.UNKNOWN) worstCondition = h.condition
                    } else {
                        flushSegment()
                        segStart = hour
                        segEnd = hour
                        maxProb = h.precipProb
                        worstCondition = h.condition
                    }
                }
            }
        }
        flushSegment()
        return segments
    }

    private fun fetchJson(url: String): JSONObject? {
        return try {
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                JSONObject(body)
            }
        } catch (e: Exception) {
            null
        }
    }
}
