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
                isDay = isDay
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 按城市名搜索经纬度（Open-Meteo Geocoding 免 Key）
     */
    suspend fun searchCity(name: String): List<GeoResult> = withContext(Dispatchers.IO) {
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            java.net.URLEncoder.encode(name, "UTF-8") +
            "&count=5&language=zh&format=json"
        try {
            val json = fetchJson(url) ?: return@withContext emptyList()
            val arr = json.optJSONArray("results") ?: JSONArray()
            val list = mutableListOf<GeoResult>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val nm = o.optString("name")
                val country = o.optString("country")
                val admin = o.optString("admin1")
                val full = listOf(nm, admin, country).filter { it.isNotBlank() }.joinToString(" ")
                list.add(
                    GeoResult(
                        cityName = full,
                        latitude = o.optDouble("latitude"),
                        longitude = o.optDouble("longitude")
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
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
