package com.mohuan.app.weather

import android.content.Context
import android.location.Geocoder
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 定位服务：优先使用 Google Play 定位，失败时回退 Geocoder
 */
object LocationHelper {

    /**
     * 获取当前城市（自动定位）。返回 null 表示定位失败。
     */
    suspend fun getCurrentCity(context: Context): GeoResult? = withContext(Dispatchers.IO) {
        try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val result = suspendCancellableCoroutine { cont ->
                client.lastLocation.addOnSuccessListener { loc ->
                    if (cont.isActive) {
                        if (loc != null) {
                            cont.resume(GeoResult("", loc.latitude, loc.longitude))
                        } else {
                            cont.resume(GeoResult("", 0.0, 0.0))
                        }
                    }
                }.addOnFailureListener {
                    if (cont.isActive) cont.resume(GeoResult("", 0.0, 0.0))
                }
            }
            if (result.latitude != 0.0) {
                val name = resolveCityName(context, result.latitude, result.longitude)
                    ?: "当前位置"
                result.copy(cityName = name)
            } else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 按经纬度反查城市名
     */
    private fun resolveCityName(context: Context, lat: Double, lng: Double): String? {
        return try {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(lat, lng, 1)
            addresses?.firstOrNull()?.let { addr ->
                addr.locality ?: addr.subAdminArea ?: addr.adminArea ?: addr.countryName
            }
        } catch (e: Exception) {
            null
        }
    }
}
