package com.mohuan.app.weather

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 天气服务：使用 Open-Meteo 免 Key 接口
 * 支持按经纬度查询实时天气与今日预报
 */
class WeatherService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * 按经纬度获取实时天气 + 今日预报
     */
    suspend fun getWeatherByLocation(lat: Double, lng: Double, cityName: String = ""): Result<WeatherInfo> {
        val url = buildString {
            append("https://api.open-meteo.com/v1/forecast?")
            append("latitude=$lat&longitude=$lng")
            append("&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,precipitation")
            append("&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            append("&timezone=auto")
            append("&forecast_days=1")
        }
        return try {
            val json = fetchJson(url)
            val current = json.getJSONObject("current")
            val daily = json.getJSONObject("daily")

            val temp = current.optDouble("temperature_2m", 0.0)
            val feels = current.optDouble("apparent_temperature", temp)
            val humidity = current.optInt("relative_humidity_2m", 0)
            val code = current.optInt("weather_code", 0)
            val isDay = current.optInt("is_day", 1) == 1
            val wind = current.optDouble("wind_speed_10m", 0.0)
            val precip = current.optDouble("precipitation", 0.0)

            val maxArr = daily.optJSONArray("temperature_2m_max")
            val minArr = daily.optJSONArray("temperature_2m_min")
            val precipProbArr = daily.optJSONArray("precipitation_probability_max")
            val tMax = maxArr?.optDouble(0) ?: temp
            val tMin = minArr?.optDouble(0) ?: temp
            val precipProb = precipProbArr?.optInt(0) ?: if (precip > 0) 60 else 0

            val info = WeatherInfo(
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
            Result.success(info)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 按城市名搜索经纬度（Open-Meteo Geocoding 免 Key）
     */
    suspend fun searchCity(name: String): List<GeoResult> {
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            java.net.URLEncoder.encode(name, "UTF-8") +
            "&count=5&language=zh&format=json"
        return try {
            val json = fetchJson(url)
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

    private fun fetchJson(url: String): JSONObject {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("empty body")
            return JSONObject(body)
        }
    }
}
