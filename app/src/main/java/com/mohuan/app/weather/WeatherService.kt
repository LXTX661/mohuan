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

            // 备选方案：无 Key 时无法用和风，改用 qweather 免费版也需要 key；
            // 这里退而求其次：若 Open-Meteo 失败，返回明确的失败结果
            Result.failure(IOException("天气服务暂不可用，请稍后重试或手动选择城市"))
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
