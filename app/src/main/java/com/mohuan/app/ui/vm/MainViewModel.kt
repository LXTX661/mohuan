package com.mohuan.app.ui.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mohuan.app.MohuanApp
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingRepository
import com.mohuan.app.data.PhotoStore
import com.mohuan.app.gap.GapAnalysis
import com.mohuan.app.gap.GapEngine
import com.mohuan.app.recommend.OutfitEngine
import com.mohuan.app.recommend.OutfitRecommendation
import com.mohuan.app.weather.LocationCache
import com.mohuan.app.weather.LocationHelper
import com.mohuan.app.weather.WeatherInfo
import com.mohuan.app.weather.WeatherService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.mohuan.app.data.Season

/**
 * 主 ViewModel：串联数据、天气、推荐、缺口分析
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo: ClothingRepository
    private val weatherService = WeatherService()
    private val outfitEngine = OutfitEngine()
    private val gapEngine = GapEngine()

    private val _wardrobe = MutableStateFlow<List<ClothingItem>>(emptyList())
    val wardrobe: StateFlow<List<ClothingItem>> = _wardrobe.asStateFlow()

    private val _weather = MutableStateFlow<WeatherInfo?>(null)
    val weather: StateFlow<WeatherInfo?> = _weather.asStateFlow()

    private val _recommendation = MutableStateFlow<OutfitRecommendation?>(null)
    val recommendation: StateFlow<OutfitRecommendation?> = _recommendation.asStateFlow()

    private val _gap = MutableStateFlow<GapAnalysis?>(null)
    val gap: StateFlow<GapAnalysis?> = _gap.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _currentSeason = MutableStateFlow(currentSeasonByDate())
    val currentSeason: StateFlow<Season> = _currentSeason.asStateFlow()

    init {
        val app = application as MohuanApp
        repo = ClothingRepository(app.database.clothingDao())
        observeWardrobe()
        // 启动时先加载缓存位置，秒开显示上次天气
        loadCachedWeather()
    }

    /**
     * 启动时加载上次定位的缓存，立即显示天气（不阻塞），后台再静默刷新
     */
    private fun loadCachedWeather() {
        val cached = LocationCache.load(getApplication())
        if (cached != null) {
            viewModelScope.launch {
                weatherService.getWeatherByLocation(cached.latitude, cached.longitude, cached.cityName)
                    .onSuccess { w ->
                        _weather.value = w
                        _recommendation.value = outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value)
                    }
            }
        }
    }

    /**
     * 后台静默刷新定位：启动时自动调用，发现位置变化则更新天气
     */
    fun silentRefreshLocation() {
        viewModelScope.launch {
            // 无权限则跳过静默刷新（避免反复弹授权）
            if (!hasLocationPermission()) return@launch
            val geo = LocationHelper.getCurrentCity(getApplication())
            if (geo != null) {
                val cached = LocationCache.load(getApplication())
                // 位置变化超过阈值（约 1 公里）才更新，避免频繁刷新
                val moved = cached == null ||
                    distanceKm(cached.latitude, cached.longitude, geo.latitude, geo.longitude) > 1.0
                if (moved) {
                    LocationCache.save(getApplication(), geo)
                    val result = weatherService.getWeatherByLocation(geo.latitude, geo.longitude, geo.cityName)
                    result.onSuccess { w ->
                        _weather.value = w
                        _recommendation.value = outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value)
                    }
                }
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        val ctx = getApplication<Application>()
        return android.content.pm.PackageManager.PERMISSION_GRANTED ==
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) ||
            android.content.pm.PackageManager.PERMISSION_GRANTED ==
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
    }

    private fun observeWardrobe() {
        viewModelScope.launch {
            repo.observeAll().collect { list ->
                _wardrobe.value = list
                // 衣物变化后自动重新分析缺口
                _gap.value = gapEngine.analyze(list, _currentSeason.value)
            }
        }
    }

    fun addItem(item: ClothingItem, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.add(item)
            onDone()
        }
    }

    fun updateItem(item: ClothingItem) {
        viewModelScope.launch { repo.update(item) }
    }

    fun deleteItem(item: ClothingItem) {
        viewModelScope.launch {
            repo.delete(item)
            PhotoStore.deleteImage(item.photoPath)
        }
    }

    fun setSeason(season: Season) {
        _currentSeason.value = season
        viewModelScope.launch {
            _gap.value = gapEngine.analyze(_wardrobe.value, season)
            refreshRecommendation()
        }
    }

    /**
     * 自动定位并获取天气，然后生成推荐
     */
    fun refreshWithAutoLocation() {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            val geo = LocationHelper.getCurrentCity(getApplication())
            if (geo != null) {
                LocationCache.save(getApplication(), geo)
                val result = weatherService.getWeatherByLocation(geo.latitude, geo.longitude, geo.cityName)
                result.onSuccess { w ->
                    _weather.value = w
                    _recommendation.value = outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value)
                }.onFailure {
                    _error.value = "已定位到 ${geo.cityName}，但天气数据获取失败，请检查网络后重试"
                }
            } else {
                _error.value = "定位失败，请确保已开启定位服务（GPS/网络定位）后重试"
            }
            _loading.value = false
        }
    }

    /**
     * 按城市名获取天气
     */
    fun refreshByCity(cityName: String) {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            val cities = weatherService.searchCity(cityName)
            if (cities.isNotEmpty()) {
                val c = cities.first()
                val result = weatherService.getWeatherByLocation(c.latitude, c.longitude, c.cityName)
                result.onSuccess { w ->
                    _weather.value = w
                    _recommendation.value = outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value)
                }.onFailure {
                    _error.value = "获取天气失败，请检查网络"
                }
            } else {
                _error.value = "未找到该城市，请检查城市名"
            }
            _loading.value = false
        }
    }

    fun refreshRecommendation() {
        val w = _weather.value ?: return
        _recommendation.value = outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value)
    }

    fun refreshGap() {
        _gap.value = gapEngine.analyze(_wardrobe.value, _currentSeason.value)
    }

    fun clearError() { _error.value = null }

    private fun currentSeasonByDate(): Season {
        val month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1
        return when (month) {
            3, 4, 5 -> Season.SPRING
            6, 7, 8 -> Season.SUMMER
            9, 10, 11 -> Season.AUTUMN
            else -> Season.WINTER
        }
    }
}
