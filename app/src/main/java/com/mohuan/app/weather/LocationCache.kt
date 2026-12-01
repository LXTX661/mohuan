package com.mohuan.app.weather

import android.content.Context
import android.content.SharedPreferences

/**
 * 定位缓存：用 SharedPreferences 记住上次定位的城市和经纬度，
 * 让 App 每次打开时能秒开显示上次的天气，再后台静默刷新。
 */
object LocationCache {

    private const val PREF_NAME = "mohuan_location"
    private const val KEY_CITY = "city_name"
    private const val KEY_LAT = "latitude"
    private const val KEY_LNG = "longitude"
    private const val KEY_TIME = "timestamp"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    data class CachedLocation(
        val cityName: String,
        val latitude: Double,
        val longitude: Double
    )

    fun save(context: Context, geo: GeoResult) {
        prefs(context).edit()
            .putString(KEY_CITY, geo.cityName)
            .putFloat(KEY_LAT, geo.latitude.toFloat())
            .putFloat(KEY_LNG, geo.longitude.toFloat())
            .putLong(KEY_TIME, System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context): CachedLocation? {
        val p = prefs(context)
        val city = p.getString(KEY_CITY, null) ?: return null
        val lat = p.getFloat(KEY_LAT, Float.NaN)
        val lng = p.getFloat(KEY_LNG, Float.NaN)
        if (lat.isNaN() || lng.isNaN()) return null
        return CachedLocation(city, lat.toDouble(), lng.toDouble())
    }
}
