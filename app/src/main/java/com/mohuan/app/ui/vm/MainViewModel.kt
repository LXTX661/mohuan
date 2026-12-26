package com.mohuan.app.ui.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mohuan.app.MohuanApp
import com.mohuan.app.ai.ClothingRecognizer
import com.mohuan.app.ai.HunyuanImageGen
import com.mohuan.app.ai.HunyuanOutfitAi
import com.mohuan.app.ai.RecognizedClothing
import com.mohuan.app.cloud.CloudSync
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingRepository
import com.mohuan.app.data.PhotoStore
import com.mohuan.app.gap.GapAnalysis
import com.mohuan.app.gap.GapEngine
import com.mohuan.app.recommend.Outfit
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.mohuan.app.data.Season

/**
 * 主 ViewModel：串联数据、天气、推荐、缺口分析、云同步
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo: ClothingRepository
    private val weatherService = WeatherService()
    private val outfitEngine = OutfitEngine()
    private val gapEngine = GapEngine()
    val cloud = CloudSync(application)

    /** AI 搭配增强器（腾讯云混元）。失败时自动回退纯规则结果 */
    private val outfitAi = HunyuanOutfitAi()

    /** 衣物拍照识别器（腾讯云混元 hy4-flash 图片理解） */
    private val clothingRecognizer = ClothingRecognizer()

    /** 混元图生图美化器（Hy-Image-3.5，用于「拍照不好看→换更好看的同款图」） */
    private val imageGen = HunyuanImageGen()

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

    /**
     * 推断的「当前季节」：综合 当前气温（优先）+ 当前日期 + 当前定位（含在 WeatherInfo 里）
     * 用于衣橱里打开分类时自动定位到当前季节。
     */
    private val _inferredSeason = MutableStateFlow(currentSeasonByDate())
    val inferredSeason: StateFlow<Season> = _inferredSeason.asStateFlow()

    /** 是否为「今日推荐」模式（按当前实时气温推荐，不锁定季节） */
    private val _isTodayRecommend = MutableStateFlow(true)
    val isTodayRecommend: StateFlow<Boolean> = _isTodayRecommend.asStateFlow()

    /** 「指定一件衣服搭配」的结果（用户选一件衣服，围绕它推荐上装/下装/鞋子） */
    private val _anchorRecommendation = MutableStateFlow<OutfitRecommendation?>(null)
    val anchorRecommendation: StateFlow<OutfitRecommendation?> = _anchorRecommendation.asStateFlow()

    /** 主界面「场景搜索」的结果（用户输入 去哪/干嘛 → 筛选合适搭配） */
    private val _scenarioRecommendation = MutableStateFlow<OutfitRecommendation?>(null)
    val scenarioRecommendation: StateFlow<OutfitRecommendation?> = _scenarioRecommendation.asStateFlow()

    /** 当前场景搜索词（空串 = 未搜索） */
    private val _scenarioQuery = MutableStateFlow("")
    val scenarioQuery: StateFlow<String> = _scenarioQuery.asStateFlow()

    /** 场景搜索是否加载中 */
    private val _scenarioLoading = MutableStateFlow(false)
    val scenarioLoading: StateFlow<Boolean> = _scenarioLoading.asStateFlow()

    /** 当前选中的「指定搭配」衣服（用于刷新时重新生成，clearAnchorRecommendation 时清空） */
    private var anchorItem: ClothingItem? = null

    // 登录状态（云端同步）
    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    /** 登录状态是否已经过真实验证（token 有效性校验完成） */
    private val _loginVerified = MutableStateFlow(false)
    val loginVerified: StateFlow<Boolean> = _loginVerified.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    init {
        val app = application as MohuanApp
        repo = ClothingRepository(app.database.clothingDao())
        cloud.restoreSession()
        _isLoggedIn.value = cloud.isLoggedIn
        observeWardrobe()
        // 启动时先加载缓存位置，秒开显示上次天气
        loadCachedWeather()
        // 启动时真实校验登录状态（token 是否过期/失效），校验完成后才点亮绿色登录态
        verifyLoginState()
        // 注意：不再启动时自动同步云端，改为用户手动点「本地→云端」「云端→本地」按钮
    }

    /**
     * 真实校验登录状态：调用云端带鉴权的轻量请求，确认 token 仍有效。
     * 校验通过 → 保持已登录；校验失败 → 视为未登录（token 失效），并清除本地失效会话。
     */
    private fun verifyLoginState() {
        if (!cloud.isLoggedIn) {
            _loginVerified.value = true
            return
        }
        viewModelScope.launch {
            val valid = cloud.verifySession()
            if (!valid) {
                // token 已失效：清除本地失效会话，避免后续同步反复报错
                cloud.clearSession()
                _isLoggedIn.value = false
            }
            _loginVerified.value = true
        }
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
                        applyWeather(w)
                        refreshRecommendation()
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
                        applyWeather(w)
                        refreshRecommendation()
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
            // 不再自动上传云端，统一由用户手动点「本地→云端」按钮同步
        }
    }

    /**
     * 拍照识别衣物：调用混元 hy4-flash 图片理解，识别类别/细分/颜色/厚度/季节/风格。
     * 成功返回识别结果，失败返回 null（UI 回退手动填写）。
     */
    suspend fun recognizeClothing(imagePath: String): RecognizedClothing? {
        return clothingRecognizer.recognize(imagePath)
    }

    /**
     * 用混元图生图生成「同款衣物」美化图（原图作为参考，生成更清晰好看的版本）。
     * 生成的图片会保存到衣橱照片目录；失败时返回空列表，并通过 [ImageGenResult.error] 透传真实原因。
     * @param subtype 细分类型（可选，让修复指令更精准）
     * @param thickness 厚度（可选）
     */
    suspend fun generateClothingImages(
        imagePath: String,
        category: String,
        color: String,
        count: Int = 3,
        subtype: String = "",
        thickness: String = ""
    ): ImageGenResult {
        // 直接保存到衣橱照片目录，确保生成的图片与普通衣物照片一样被正确管理（同步/删除）
        val saveDir = java.io.File(getApplication<Application>().filesDir, "wardrobe_photos")
        val images = imageGen.generate(imagePath, category, color, count, saveDir, subtype, thickness)
        return ImageGenResult(images, imageGen.lastError)
    }

    /**
     * 保存编辑后的衣物。
     * 已上传云端（cloudId>0）的衣物被编辑后，不再自动上传，而是标记 dirty=true
     * （衣橱里显示「已修改」标识），由用户点「上传」单独同步；上传成功后 dirty 清掉。
     */
    fun updateItem(item: ClothingItem, withPhoto: Boolean = false) {
        viewModelScope.launch {
            // 已上传云端的衣物：修改后打「待上传」标识，等待用户单独上传
            val toSave = if (item.cloudId > 0 && cloud.isLoggedIn) item.copy(dirty = true) else item
            repo.update(toSave)
            // 未上传云端的衣物：不需要 dirty 标记（本身就是「未上传」状态）
        }
    }

    /**
     * 单件上传：把一件衣物单独上传到云端（不影响其他衣物）。
     * - 未上传（cloudId <= 0）：上传照片 + 新增云端记录，回写 cloudId
     * - 已上传且被修改（dirty）：更新云端记录（含照片），清掉 dirty
     * @return 成功与否（通过回调返回，便于 UI 提示）
     */
    fun pushSingleItem(item: ClothingItem, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            if (!cloud.isLoggedIn) {
                onDone(false, "请先登录云同步")
                return@launch
            }
            try {
                if (item.cloudId <= 0) {
                    // 第一次上传：新增
                    val cloudId = cloud.pushNewItem(item)
                    if (cloudId != null && cloudId > 0) {
                        repo.update(item.copy(cloudId = cloudId, dirty = false))
                        onDone(true, "已上传到云端")
                    } else {
                        onDone(false, "上传失败，请检查网络后重试")
                    }
                } else {
                    // 已上传过：更新内容（含照片）
                    val ok = cloud.pushUpdateItem(item, withPhoto = true)
                    if (ok) {
                        repo.update(item.copy(dirty = false))
                        onDone(true, "修改已上传到云端")
                    } else {
                        onDone(false, "上传失败，请检查网络后重试")
                    }
                }
            } catch (e: Exception) {
                onDone(false, "上传失败：${e.message ?: "未知错误"}")
            }
        }
    }

    fun deleteItem(item: ClothingItem) {
        viewModelScope.launch {
            // 1. 删除本地记录 + 本地照片
            repo.delete(item)
            PhotoStore.deleteImage(item.photoPath)
            // 2. 若已登录且该衣物已同步到云端，同步删除云端记录，避免「云端→本地」时又被拉回来
            if (cloud.isLoggedIn && item.cloudId > 0) {
                cloud.pushDeleteItem(item.cloudId)
            }
        }
    }

    // ============ 云端登录与同步 ============

    fun sendOtp(phone: String, onResult: (verificationId: String?, error: String?) -> Unit) {
        viewModelScope.launch {
            val vid = cloud.sendOtp(cloud.auth.formatPhone(phone))
            if (vid != null) {
                onResult(vid, null)
            } else {
                // 透传云端真实错误原因，便于用户定位（如短信额度用尽、格式错误等）
                onResult(null, cloud.auth.lastOtpError ?: "验证码发送失败，请检查手机号或稍后重试")
            }
        }
    }

    fun login(phone: String, verificationId: String, code: String, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val ok = cloud.login(cloud.auth.formatPhone(phone), verificationId, code)
            _isLoggedIn.value = cloud.isLoggedIn
            _loginVerified.value = true // 刚登录成功，token 已验证有效
            if (ok) {
                onResult(true, null)
                // 登录成功后不再自动同步，由用户手动点按钮决定同步方向
            } else {
                onResult(false, "验证码错误或已过期，请重试")
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            cloud.logout()
            _isLoggedIn.value = false
            _loginVerified.value = true
        }
    }

    /**
     * 手动同步：本地 → 云端（批量一键上传）。
     * 只上传「尚未上传云端」（cloudId <= 0）和「已修改待上传」（dirty）的衣物，
     * 不再对无修改的已同步衣物重复上传（修复「一上传就全部重传一遍」的问题）。
     */
    fun pushLocalToCloud() {
        viewModelScope.launch {
            if (!cloud.isLoggedIn) {
                _syncMessage.value = "请先登录云同步"
                return@launch
            }
            _syncing.value = true
            try {
                val local = repo.getAll()
                // 只处理需要上传的：未上传的 + 修改过待上传的
                val pending = local.filter { it.cloudId <= 0 || it.dirty }
                if (local.isEmpty()) {
                    _syncMessage.value = "本地暂无衣物，无需同步"
                    return@launch
                }
                if (pending.isEmpty()) {
                    _syncMessage.value = "所有衣物都已是最新，无需上传"
                    return@launch
                }
                var okCount = 0
                var failCount = 0
                var done = 0
                for (item in pending) {
                    done++
                    _syncMessage.value = "正在上传 ${item.category}…（${done}/${pending.size}）"
                    val cloudId = if (item.cloudId <= 0) {
                        cloud.pushNewItem(item)
                    } else {
                        // 已上传且被修改：更新云端 + 回写状态（CloudItem 更新返回 Boolean，复用 cloudId 保持非空）
                        val ok = cloud.pushUpdateItem(item, withPhoto = true)
                        if (ok) item.cloudId else null
                    }
                    if (cloudId != null && cloudId > 0) {
                        repo.update(item.copy(cloudId = cloudId, dirty = false))
                        okCount++
                    } else {
                        failCount++
                    }
                }
                _syncMessage.value = if (failCount == 0)
                    "上传完成：成功 $okCount 件"
                else
                    "上传完成：成功 $okCount 件，失败 $failCount 件（可稍后重试）"
            } finally {
                _syncing.value = false
            }
        }
    }

    /**
     * 手动同步：云端 → 本地。
     * 拉取云端所有衣物，把本地没有的（按 cloudId 去重）下载到本地（含照片）。
     */
    fun pullCloudToLocal() {
        viewModelScope.launch {
            if (!cloud.isLoggedIn) {
                _syncMessage.value = "请先登录云同步"
                return@launch
            }
            _syncing.value = true
            try {
                _syncMessage.value = "正在从云端拉取衣物…"
                val cloudItems = cloud.pullAll()
                if (cloudItems.isEmpty()) {
                    _syncMessage.value = "云端暂无衣物数据"
                    return@launch
                }
                val local = repo.getAll()
                val localCloudIds = local.mapNotNull { it.cloudId }.filter { it > 0 }.toSet()

                var added = 0
                var photoFail = 0
                for (ci in cloudItems) {
                    // 云端有、本地没有对应 cloudId → 下载到本地（含照片）
                    if (ci.id !in localCloudIds) {
                        val localPhotoPath = downloadPhoto(ci.photoUrl) ?: ""
                        if (localPhotoPath.isBlank()) photoFail++
                        repo.add(
                            ClothingItem(
                                photoPath = localPhotoPath,
                                category = ci.category,
                                season = ci.season,
                                color = ci.color,
                                thickness = ci.thickness,
                                isWarm = ci.isWarm,
                                isWaterproof = ci.isWaterproof,
                                styleTags = ci.styleTags,
                                note = ci.note,
                                subtype = ci.subtype,
                                aiRecognized = false,
                                cloudId = ci.id
                            )
                        )
                        added++
                    }
                }
                _syncMessage.value = if (photoFail == 0)
                    "云端拉取完成：新增 $added 件"
                else
                    "云端拉取完成：新增 $added 件，其中 $photoFail 件照片下载失败"
            } finally {
                _syncing.value = false
            }
        }
    }

    /** 下载云端照片到本地，返回本地路径；失败返回空串 */
    private suspend fun downloadPhoto(url: String): String {
        if (url.isBlank()) return ""
        return withContext(Dispatchers.IO) {
            try {
                // 通过云客户端下载（正确端点 + Authorization 头），返回文件字节
                val bytes = cloud.wardrobe.downloadPhoto(url) ?: return@withContext ""
                val dir = java.io.File(getApplication<Application>().filesDir, "wardrobe_photos")
                if (!dir.exists()) dir.mkdirs()
                val name = "IMG_${System.currentTimeMillis()}.jpg"
                val target = java.io.File(dir, name)
                target.writeBytes(bytes)
                target.absolutePath
            } catch (e: Exception) {
                ""
            }
        }
    }

    /**
     * 选择季节或「今日推荐」。
     * - 选具体季节：锁定该季节推荐
     * - 选「今日推荐」（传 ALL_SEASON 作为标记）：按当前实时气温，把所有可穿衣物都纳入搭配
     */
    fun selectSeasonOrToday(season: Season) {
        // 「今日推荐」用 ALL_SEASON 作为入口标记
        val isToday = season == Season.ALL_SEASON
        _isTodayRecommend.value = isToday
        if (isToday) {
            // 今日推荐：不锁定季节，保留当前自然季节仅用于兜底，按气温生成全部搭配
            _currentSeason.value = currentSeasonByDate()
        } else {
            _currentSeason.value = season
        }
        viewModelScope.launch {
            _gap.value = gapEngine.analyze(_wardrobe.value, _currentSeason.value)
            refreshRecommendation()
        }
    }

    fun setSeason(season: Season) {
        _isTodayRecommend.value = false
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
                    applyWeather(w)
                    refreshRecommendation()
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
     * 按城市名获取天气（手动输入路径：先搜索城市经纬度，再查天气）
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
                    applyWeather(w)
                    refreshRecommendation()
                }.onFailure {
                    _error.value = "获取天气失败，请检查网络"
                }
            } else {
                _error.value = "未找到该城市，请检查城市名"
            }
            _loading.value = false
        }
    }

    /**
     * 按城市名 + 经纬度获取天气（点联想候选路径：直接拿经纬度查天气，不再二次搜索）
     */
    fun refreshByCityGeo(cityName: String, lat: Double, lng: Double) {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            val result = weatherService.getWeatherByLocation(lat, lng, cityName)
            result.onSuccess { w ->
                applyWeather(w)
                refreshRecommendation()
            }.onFailure {
                _error.value = "获取天气失败，请检查网络"
            }
            _loading.value = false
        }
    }

    fun refreshRecommendation(shuffle: Boolean = false) {
        val w = _weather.value ?: return
        // 1. 先用本地规则引擎同步生成推荐（秒开，不阻塞）
        val ruleResult = if (_isTodayRecommend.value) {
            outfitEngine.recommendToday(_wardrobe.value, w, shuffle)
        } else {
            outfitEngine.recommend(_wardrobe.value, w, _currentSeason.value, shuffle)
        }
        _recommendation.value = ruleResult

        // 2. 后台调用混元 AI 增强：成功后替换为 AI 优化过的结果，失败保持规则结果
        //    注意：shuffle（刷新一批）时不走 AI 增强，避免 AI 校验把随机结果拉回固定排序
        //    目标季节：今日推荐模式传 null（按气温），否则传当前选定季节，让 AI 校验季节合理性
        if (!shuffle && ruleResult.outfits.isNotEmpty()) {
            val targetSeason = if (_isTodayRecommend.value) null else _currentSeason.value
            viewModelScope.launch {
                val enhanced = outfitAi.enhance(_wardrobe.value, w, ruleResult.outfits, targetSeason)
                if (enhanced.isNotEmpty() && enhanced != ruleResult.outfits) {
                    _recommendation.value = ruleResult.copy(outfits = enhanced)
                }
            }
        }
    }

    fun refreshGap() {
        _gap.value = gapEngine.analyze(_wardrobe.value, _currentSeason.value)
    }

    /**
     * 「指定一件衣服搭配」：围绕用户选中的 [anchor] 衣服，生成完整穿搭（上装/下装/鞋子等）。
     * 无需天气也可基于衣橱结构搭配；有天气时进一步按温度/降雨选外套与鞋子。
     * @param shuffle true 时打乱候选并抖动评分，用于「刷新一批」拿到不同搭配
     */
    fun recommendForItem(anchor: ClothingItem, shuffle: Boolean = false) {
        anchorItem = anchor
        val w = _weather.value
        val all = _wardrobe.value
        viewModelScope.launch {
            val result = if (w != null) {
                outfitEngine.recommendForItem(anchor, all, w, shuffle)
            } else {
                // 无天气数据：用默认 18℃ 兜底，仍能按衣橱结构搭配
                val fallback = WeatherInfo(
                    cityName = "未知", weatherDesc = "—",
                    temperature = 18.0, feelsLike = 18.0,
                    tempMin = 15.0, tempMax = 22.0, humidity = 50,
                    precipProbability = 0, weatherCode = 0
                )
                outfitEngine.recommendForItem(anchor, all, fallback, shuffle)
            }
            _anchorRecommendation.value = result
        }
    }

    /**
     * 刷新一批穿搭：
     * - 若当前正在看「指定一件衣服搭配」，就围绕那件衣服换一批；
     * - 否则刷新「今日推荐/季节推荐」换一批。
     */
    fun refreshOutfits() {
        val anchor = anchorItem
        if (anchor != null) {
            recommendForItem(anchor, shuffle = true)
        } else {
            refreshRecommendation(shuffle = true)
        }
    }

    /** 清除「指定一件衣服搭配」的结果，回到默认推荐（看完搭配方案后「恢复默认」） */
    fun clearAnchorRecommendation() {
        _anchorRecommendation.value = null
        anchorItem = null
    }

    /**
     * 主界面「场景搜索」：用户输入 要去哪/要干嘛 → 从当前候选搭配里筛选合适搭配。
     * 流程：先用规则引擎拿候选 → AI(视觉) 按场景挑选排序 → 失败则本地关键词兜底。
     */
    fun searchByScenario(query: String) {
        val q = query.trim()
        _scenarioQuery.value = q
        if (q.isBlank()) {
            _scenarioRecommendation.value = null
            return
        }
        // 无天气数据时用默认 18℃ 兜底，保证场景搜索仍可用
        val w = _weather.value ?: WeatherInfo(
            cityName = "未知", weatherDesc = "—",
            temperature = 18.0, feelsLike = 18.0,
            tempMin = 15.0, tempMax = 22.0, humidity = 50,
            precipProbability = 0, weatherCode = 0
        )
        val all = _wardrobe.value

        // 1. 规则引擎拿候选（不 shuffle，展示能用的整套候选）
        val base = run {
            val r = if (_isTodayRecommend.value) outfitEngine.recommendToday(all, w)
            else outfitEngine.recommend(all, w, _currentSeason.value)
            r.outfits
        }
        if (base.isEmpty()) {
            _scenarioRecommendation.value = OutfitRecommendation(
                outfits = emptyList(),
                tips = listOf("当前没有可选的搭配，可先添加衣物或换个季节看看。"),
                weatherSummary = ""
            )
            return
        }

        // 2. 本地关键词兜底候选（先立即可用，AI 回来再替换）
        val localHits = localScenarioMatch(base, q)
        _scenarioRecommendation.value = OutfitRecommendation(
            outfits = localHits,
            tips = buildScenarioTips(q, localHits.size, fromAi = false),
            weatherSummary = ""
        )

        // 3. 后台调用 AI（视觉）按场景精选排序
        _scenarioLoading.value = true
        val targetSeason = if (_isTodayRecommend.value) null else _currentSeason.value
        viewModelScope.launch {
            try {
                val aiHits = outfitAi.filterByScenario(all, w, base, q, targetSeason)
                if (aiHits.isNotEmpty()) {
                    _scenarioRecommendation.value = OutfitRecommendation(
                        outfits = aiHits,
                        tips = buildScenarioTips(q, aiHits.size, fromAi = true),
                        weatherSummary = ""
                    )
                }
            } finally {
                _scenarioLoading.value = false
            }
        }
    }

    /** 清除场景搜索结果（清空搜索框时调用） */
    fun clearScenarioSearch() {
        _scenarioQuery.value = ""
        _scenarioRecommendation.value = null
        _scenarioLoading.value = false
    }

    /**
     * 本地关键词兜底：把场景词拆成关键词，匹配搭配的 scenes/style/reason/name/tags。
     * 常见的场景词映射表让匹配更准。
     */
    private fun localScenarioMatch(outfits: List<Outfit>, query: String): List<Outfit> {
        val q = query.trim()
        // 场景近义词表：输入词 → 可能出现在搭配里的场景/风格关键词
        val synonyms = mapOf(
            "上班" to listOf("通勤", "上班", "职场", "商务", "办公", "会议"),
            "通勤" to listOf("通勤", "上班", "职场", "商务", "办公"),
            "约会" to listOf("约会", "浪漫", "优雅", "甜美", "咖啡", "电影院"),
            "面试" to listOf("面试", "商务", "正装", "正式", "职场"),
            "运动" to listOf("运动", "健身", "跑步", "活力", "户外", "休闲"),
            "健身" to listOf("运动", "健身", "跑步", "活力", "休闲"),
            "逛街" to listOf("逛街", "购物", "休闲", "日常", "街头"),
            "旅行" to listOf("旅行", "出游", "度假", "户外", "海边", "出行"),
            "旅游" to listOf("旅行", "出游", "度假", "户外", "海边"),
            "海边" to listOf("海边", "海滩", "度假", "清凉", "夏"),
            "海滩" to listOf("海边", "海滩", "度假", "清凉", "夏"),
            "聚会" to listOf("聚会", "朋友", "派对", "休闲", "时尚", "潮流"),
            "派对" to listOf("聚会", "派对", "街头", "潮流", "时尚"),
            "校园" to listOf("校园", "学院", "学生", "日常"),
            "婚礼" to listOf("婚礼", "正式", "优雅", "礼服"),
            "电影" to listOf("电影院", "休闲", "约会", "日常"),
            "购物" to listOf("购物", "逛街", "休闲", "日常"),
            "户外" to listOf("户外", "运动", "休闲", "旅行"),
        )
        val terms = mutableListOf(q)
        synonyms[q]?.let { terms.addAll(it) }
        // 也按单字/子串匹配
        return outfits.filter { o ->
            val hay = buildString {
                append(o.name).append(' ')
                append(o.reason).append(' ')
                append(o.style).append(' ')
                o.scenes.forEach { append(it).append(' ') }
                o.tags.forEach { append(it).append(' ') }
            }
            terms.any { t -> t.isNotBlank() && hay.contains(t, ignoreCase = true) }
        }
    }

    private fun buildScenarioTips(query: String, count: Int, fromAi: Boolean): List<String> {
        return if (count > 0) listOf(
            "按「$query」为你找到 $count 套合适搭配" + if (fromAi) "（AI 场景精选）" else ""
        ) else listOf("没找到适合「$query」的搭配，换个说法试试，或直接看下面的推荐。")
    }

    fun clearError() { _error.value = null }

    /** 设置天气并同步更新「推断当前季节」（气温优先，缺失时用日期） */
    private fun applyWeather(w: WeatherInfo) {
        _weather.value = w
        _inferredSeason.value = computeInferredSeason(w)
    }

    /**
     * 推断当前季节：综合「实时气温（来自当前定位的天气）+ 当前日期」。
     * 规则：
     *  - 极值气温直接定季：≥28℃ → 夏；≤5℃ → 冬（气温比日期更准，跨地域如南方/北方也适用）
     *  - 温和区间（5~28℃）：结合日期判断春秋，气温偏暖更偏春、偏凉更偏秋
     *  - 无有效气温数据时退回按日期
     */
    private fun computeInferredSeason(w: WeatherInfo?): Season {
        if (w == null) return currentSeasonByDate()
        val t = w.temperature
        // 有效气温判定：全为 0 视为没取到数据
        if (t == 0.0 && w.feelsLike == 0.0 && w.tempMax == 0.0) return currentSeasonByDate()
        return when {
            t >= 28.0 -> Season.SUMMER
            t <= 5.0 -> Season.WINTER
            else -> {
                // 温和区间：用日期判断春/秋/冬/夏，并用气温微调
                when (val byDate = currentSeasonByDate()) {
                    Season.SPRING -> if (t >= 24.0) Season.SPRING else Season.SPRING
                    Season.SUMMER -> if (t <= 18.0) Season.SPRING else Season.SUMMER
                    Season.AUTUMN -> Season.AUTUMN
                    Season.WINTER -> if (t >= 20.0) Season.AUTUMN else Season.WINTER
                    else -> byDate
                }
            }
        }
    }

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

/**
 * 图生图美化结果：成功时 [images] 非空；失败时 [images] 为空、[error] 携带真实原因。
 */
data class ImageGenResult(
    val images: List<String>,
    val error: String? = null
)
