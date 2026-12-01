package com.mohuan.app.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 定位服务：使用 Android 原生 LocationManager（兼容所有国产手机，无需 Google Play Services）。
 *
 * 依次尝试：
 * 1. 最后已知位置（lastKnownLocation，最快）
 * 2. 单次实时定位（requestSingleUpdate，网络 + GPS 双源）
 */
object LocationHelper {

    /**
     * 获取当前城市（自动定位）。返回 null 表示定位失败。
     */
    suspend fun getCurrentCity(context: Context): GeoResult? = withContext(Dispatchers.IO) {
        // 无定位权限时直接返回 null
        if (!hasLocationPermission(context)) return@withContext null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        // 1. 先尝试最后已知位置（最快）
        val cached = getLastKnownLocation(lm)
        if (cached != null) {
            return@withContext buildGeo(context, cached)
        }

        // 2. 单次实时定位（网络 + GPS 双源，谁先返回用谁）
        val fresh = requestSingleLocation(lm)
        if (fresh != null) {
            return@withContext buildGeo(context, fresh)
        }

        null
    }

    private fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun getLastKnownLocation(lm: LocationManager): Location? {
        return try {
            var best: Location? = null
            val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            for (p in providers) {
                val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
                if (best == null || loc.time > best.time) best = loc
            }
            best
        } catch (e: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocation(lm: LocationManager): Location? {
        return suspendCancellableCoroutine { cont ->
            var finished = false
            fun deliver(loc: Location?) {
                if (!finished) {
                    finished = true
                    if (cont.isActive) cont.resume(loc)
                }
            }

            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { lm.removeUpdates(this) }
                    deliver(location)
                }

                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

                override fun onProviderEnabled(provider: String) {}

                override fun onProviderDisabled(provider: String) {}
            }

            // 超时保护：6 秒内拿不到就放弃（缩短等待，避免定位时间过长）
            val looper = Looper.getMainLooper()
            val timeoutRunnable = Runnable { deliver(null) }
            android.os.Handler(looper).postDelayed(timeoutRunnable, 6000)

            cont.invokeOnCancellation {
                android.os.Handler(looper).removeCallbacks(timeoutRunnable)
                runCatching { lm.removeUpdates(listener) }
            }

            val providers = mutableListOf<String>()
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER)
            if (providers.isEmpty()) {
                // 没有任何定位源开启
                deliver(null)
                return@suspendCancellableCoroutine
            }

            for (p in providers) {
                try {
                    // 用 requestLocationUpdates 兼容所有 API（拿到第一个定位后 removeUpdates）
                    @Suppress("DEPRECATION")
                    lm.requestLocationUpdates(p, 0L, 0f, listener, looper)
                } catch (e: Exception) {
                    // 单个 provider 失败继续尝试下一个
                }
            }
        }
    }

    /**
     * 把 Location 转成 GeoResult（含反查城市名）
     */
    private fun buildGeo(context: Context, loc: Location): GeoResult {
        val name = resolveCityName(context, loc.latitude, loc.longitude) ?: "当前位置"
        return GeoResult(name, loc.latitude, loc.longitude)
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
