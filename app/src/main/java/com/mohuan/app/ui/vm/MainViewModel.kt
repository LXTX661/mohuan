package com.mohuan.app.ui.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mohuan.app.MohuanApp
import com.mohuan.app.ai.ClothingRecognizer
import com.mohuan.app.ai.HunyuanClient
import com.mohuan.app.ai.HunyuanImageGen
import com.mohuan.app.ai.HunyuanOutfitAi
import com.mohuan.app.ai.HunyuanTryOn
import com.mohuan.app.ai.ImageBase64
import com.mohuan.app.ai.ModelPhotoStore
import com.mohuan.app.ai.RecognizedClothing
import com.mohuan.app.ai.ScreenshotItem
import com.mohuan.app.ai.ScreenshotRecognizer
import com.mohuan.app.ai.TryOnQuota
import com.mohuan.app.cloud.CloudSync
import com.mohuan.app.cloud.CloudUserData
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingRepository
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.data.OutfitRecordRepository
import com.mohuan.app.data.PhotoStore
import com.mohuan.app.data.WishItem
import com.mohuan.app.data.WishRepository
import com.mohuan.app.travel.TravelDay
import com.mohuan.app.travel.TravelPlan
import com.mohuan.app.travel.TravelPlanner
import com.mohuan.app.travel.TripPref
import com.mohuan.app.travel.SavedTravelPlanStore
import com.mohuan.app.gap.GapAnalysis
import com.mohuan.app.gap.GapEngine
import com.mohuan.app.profile.ImageDiagnosis
import com.mohuan.app.profile.ProfileBoost
import org.json.JSONObject
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.recommend.OutfitEngine
import com.mohuan.app.recommend.OutfitRecommendation
import com.mohuan.app.weather.LocationCache
import com.mohuan.app.weather.LocationHelper
import com.mohuan.app.weather.WeatherInfo
import com.mohuan.app.weather.WeatherService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

    /** 模特试穿器（把一套搭配穿到模特身上，接近实拍效果） */
    private val tryOnGen = HunyuanTryOn()

    /** 模特试穿状态：正在生成的搭配指纹（null = 没在生成） */
    private val _tryOnGenerating = MutableStateFlow<String?>(null)
    val tryOnGenerating: StateFlow<String?> = _tryOnGenerating.asStateFlow()

    /** 模特试穿结果：搭配指纹 → 试穿图本地路径 */
    private val _tryOnResults = MutableStateFlow<Map<String, String>>(emptyMap())
    val tryOnResults: StateFlow<Map<String, String>> = _tryOnResults.asStateFlow()

    /** 模特试穿失败原因（透传给界面提示）：搭配指纹 → 错误信息（只在该套搭配上显示） */
    private val _tryOnError = MutableStateFlow<Map<String, String>>(emptyMap())
    val tryOnError: StateFlow<Map<String, String>> = _tryOnError.asStateFlow()

    /** 设置某套搭配的试穿失败提示（key 为空则忽略） */
    private fun setTryOnError(cacheName: String?, msg: String?) {
        if (cacheName == null) return
        _tryOnError.value = if (msg == null) _tryOnError.value - cacheName
        else _tryOnError.value + (cacheName to msg)
    }

    /** 今日剩余试穿次数（每天上限见 TryOnQuota.MAX_PER_DAY） */
    private val _tryOnRemaining = MutableStateFlow(com.mohuan.app.ai.TryOnQuota.MAX_PER_DAY)
    val tryOnRemaining: StateFlow<Int> = _tryOnRemaining.asStateFlow()

    /** 模特底图是否已设置 */
    private val _hasModelPhoto = MutableStateFlow(false)
    val hasModelPhoto: StateFlow<Boolean> = _hasModelPhoto.asStateFlow()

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

    // ===== 模特底图（云端同步 / 试穿）状态：必须声明在 init 之前，
    // 因为 init 会调用 refreshTryOnState()/restoreModelPhotoFromCloud() 访问它们（v2.31.0 曾因声明在 init 后导致启动闪退） =====

    /** 模特底图云端同步状态：是否已上传到云端（换手机/重装后可登录恢复） */
    private val _modelCloudSynced = MutableStateFlow(false)
    val modelCloudSynced: StateFlow<Boolean> = _modelCloudSynced.asStateFlow()

    /** 模特底图上传中 */
    private val _modelUploading = MutableStateFlow(false)
    val modelUploading: StateFlow<Boolean> = _modelUploading.asStateFlow()

    /** 模特底图云端同步提示（成功/失败原因） */
    private val _modelSyncMessage = MutableStateFlow<String?>(null)
    val modelSyncMessage: StateFlow<String?> = _modelSyncMessage.asStateFlow()

    /** 模特底图换背景状态（已停用自动换背景，保留字段避免界面引用报错） */
    private val _modelBgProcessing = MutableStateFlow(false)
    val modelBgProcessing: StateFlow<Boolean> = _modelBgProcessing.asStateFlow()

    /** 模特底图换背景失败提示（可空） */
    private val _modelBgError = MutableStateFlow<String?>(null)
    val modelBgError: StateFlow<String?> = _modelBgError.asStateFlow()

    // ===== 穿着记录（闲置率统计） =====
    // 注意：必须在 init 块之前声明并在声明处直接用 application 初始化。
    // init 会调用 observeRecordsAndWish() 访问它们；若用 lateinit 在 init 里赋值，
    // 会因 Kotlin 初始化顺序（用户 init 块先执行）抛 UninitializedPropertyAccessException → 启动闪退（v2.31.0 同款事故）。
    private val recordRepo = OutfitRecordRepository((application as MohuanApp).database.outfitRecordDao())
    private val _wearRecords = MutableStateFlow<List<OutfitRecord>>(emptyList())
    val wearRecords: StateFlow<List<OutfitRecord>> = _wearRecords.asStateFlow()

    // ===== 计划购买清单 =====
    private val wishRepo = WishRepository((application as MohuanApp).database.wishDao())
    private val _wishList = MutableStateFlow<List<WishItem>>(emptyList())
    val wishList: StateFlow<List<WishItem>> = _wishList.asStateFlow()

    // ===== 出行规划 =====
    private val travelPlanner = TravelPlanner()
    private val _travelPlan = MutableStateFlow<TravelPlan?>(null)
    val travelPlan: StateFlow<TravelPlan?> = _travelPlan.asStateFlow()
    private val _travelLoading = MutableStateFlow(false)
    val travelLoading: StateFlow<Boolean> = _travelLoading.asStateFlow()
    private val _travelError = MutableStateFlow<String?>(null)
    val travelError: StateFlow<String?> = _travelError.asStateFlow()
    // 出行规划的原始入参，用于「换一批」重新生成
    private var travelParams: TravelQuery? = null

    // ===== 出行计划（保存/生效/回避）=====
    /** 当前已保存的出行计划列表（本地持久化） */
    private val _savedTravelPlans = MutableStateFlow<List<SavedTravelPlanStore.SavedPlan>>(emptyList())
    val savedTravelPlans: StateFlow<List<SavedTravelPlanStore.SavedPlan>> = _savedTravelPlans.asStateFlow()
    /** 当前「生效中」的出行计划：日期范围内且定位到计划城市（无定位时按日期兜底不算生效） */
    private val _activeTravelPlan = MutableStateFlow<SavedTravelPlanStore.SavedPlan?>(null)
    val activeTravelPlan: StateFlow<SavedTravelPlanStore.SavedPlan?> = _activeTravelPlan.asStateFlow()
    /** 本次出行规划生成时用户「我想带」的衣物 id（生成请求参数） */
    private var travelSelectedIds: List<Long> = emptyList()

    // ===== 截图试同款 =====
    private val screenshotRecognizer = ScreenshotRecognizer()
    private val _screenshotItems = MutableStateFlow<List<ScreenshotItem>>(emptyList())
    val screenshotItems: StateFlow<List<ScreenshotItem>> = _screenshotItems.asStateFlow()
    private val _screenshotRecognizing = MutableStateFlow(false)
    val screenshotRecognizing: StateFlow<Boolean> = _screenshotRecognizing.asStateFlow()
    private val _screenshotError = MutableStateFlow<String?>(null)
    val screenshotError: StateFlow<String?> = _screenshotError.asStateFlow()
    private val _screenshotTryOnGenerating = MutableStateFlow(false)
    val screenshotTryOnGenerating: StateFlow<Boolean> = _screenshotTryOnGenerating.asStateFlow()
    private val _screenshotTryOnResult = MutableStateFlow<String?>(null)
    val screenshotTryOnResult: StateFlow<String?> = _screenshotTryOnResult.asStateFlow()
    private val _screenshotTryOnError = MutableStateFlow<String?>(null)
    val screenshotTryOnError: StateFlow<String?> = _screenshotTryOnError.asStateFlow()
    /** 截图试穿后：系统从衣橱挑出的「和截图单品搭配的几套推荐搭配」 */
    private val _screenshotMatchedOutfits = MutableStateFlow<List<Outfit>>(emptyList())
    val screenshotMatchedOutfits: StateFlow<List<Outfit>> = _screenshotMatchedOutfits.asStateFlow()
    private var screenshotPath: String? = null

    // ============ 个人形象诊断 ============
    private val _diagnosis = MutableStateFlow(ImageDiagnosis.Diagnosis())
    val diagnosis: StateFlow<ImageDiagnosis.Diagnosis> = _diagnosis.asStateFlow()
    private val _diagnosisBusy = MutableStateFlow(false)
    val diagnosisBusy: StateFlow<Boolean> = _diagnosisBusy.asStateFlow()
    private val _diagnosisError = MutableStateFlow<String?>(null)
    val diagnosisError: StateFlow<String?> = _diagnosisError.asStateFlow()

    init {
        val app = application as MohuanApp
        repo = ClothingRepository(app.database.clothingDao())
        cloud.restoreSession()
        _isLoggedIn.value = cloud.isLoggedIn
        observeWardrobe()
        observeRecordsAndWish()
        refreshSavedTravelPlans()
        // 启动时先加载缓存位置，秒开显示上次天气
        loadCachedWeather()
        // 启动时真实校验登录状态（token 是否过期/失效），校验完成后才点亮绿色登录态
        verifyLoginState()
        // 模特试穿：读取当前剩余次数 + 是否已设置模特底图
        refreshTryOnState()
        // 已登录但本地没有模特底图（换手机/重装）→ 后台从云端恢复
        restoreModelPhotoFromCloud()
        // 加载本地保存的形象诊断结果
        _diagnosis.value = ImageDiagnosis.load(application)
        // 注意：不再启动时自动同步云端，改为用户手动点「本地→云端」「云端→本地」按钮
    }

    /** 刷新模特试穿相关状态（剩余次数 / 是否已设置底图 / 云端同步状态） */
    fun refreshTryOnState() {
        val ctx = getApplication<Application>()
        _tryOnRemaining.value = TryOnQuota.remaining(ctx)
        _hasModelPhoto.value = ModelPhotoStore.hasModel(ctx)
        _modelCloudSynced.value = ModelPhotoStore.isCloudSynced(ctx)
        // 启动时把本地已生成的试穿图（tryon_cache 目录）读回内存，
        // 让「已生成过」的搭配卡片直接显示「查看/重新生成」，且点击不再重新扣次数。
        loadTryOnResultsFromDisk()
    }

    /**
     * 从本地 tryon_cache 目录恢复已生成的试穿结果：
     * 文件名形如 `tryon_xxx.jpg`（首次生成）或 `tryon_xxx_1712345678901.jpg`（重新生成），
     * 统一归到同一个搭配指纹 key（去掉末尾 `_时间戳`）。
     * 同一 key 的多个文件保留最新（修改时间/文件名时间戳最大）的那张。
     */
    private fun loadTryOnResultsFromDisk() {
        val ctx = getApplication<Application>()
        val dir = java.io.File(ctx.filesDir, "tryon_cache")
        if (!dir.exists()) return
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") } ?: return
        // 同一指纹保留最新的一张
        val latest = mutableMapOf<String, java.io.File>()
        for (f in files) {
            val base = f.name.removeSuffix(".jpg")
            // 去掉末尾的 _<13位时间戳>
            val m = Regex("^(.*)_\\d{10,13}$").matchEntire(base)
            val key = if (m != null) m.groupValues[1] else base
            val existing = latest[key]
            if (existing == null || f.lastModified() > existing.lastModified()) {
                latest[key] = f
            }
        }
        if (latest.isEmpty()) return
        val merged = _tryOnResults.value.toMutableMap()
        var changed = false
        for ((key, f) in latest) {
            if (!f.exists() || f.length() <= 0) continue
            val cur = merged[key]
            // 已有内存结果且文件没变（同一路径）则不更新
            if (cur == null || !java.io.File(cur).exists()) {
                merged[key] = f.absolutePath
                changed = true
            }
        }
        if (changed) {
            _tryOnResults.value = merged
        }
    }

    /** 设置/更换模特底图（用户上传的全身照） */
    fun setModelPhoto(path: String): Boolean {
        val ctx = getApplication<Application>()
        val saved = ModelPhotoStore.save(ctx, path)
        refreshTryOnState()
        if (saved != null) syncModelPhotoToCloud()
        return saved != null
    }

    /**
     * 设置模特底图（相册 Uri）：保存用户上传的全身照，**保留原背景**（不做自动换纯色背景），
     * 并自动上传到云端（同一账号换手机/重装后自动恢复，不用每次重新上传）。
     *
     * 说明：v2.30.0 曾尝试自动把背景换成纯色，但图生图模型抠图边缘不精细
     * （头发/衣物/鞋子边缘发虚、有涂抹感），经用户确认已**回退**为保留原图背景。
     */
    fun setModelPhotoFromUri(uri: android.net.Uri) {
        val ctx = getApplication<Application>()
        val saved = ModelPhotoStore.saveFromUri(ctx, uri)
        if (saved == null) {
            _modelBgError.value = "照片保存失败，请重试"
            return
        }
        refreshTryOnState()
        // 新图 → 自动上传云端（已登录时）
        syncModelPhotoToCloud()
    }

    /**
     * 把模特底图上传到云端（自动同步）。
     * - 未登录：不上传，提示「登录后可同步到云端」
     * - 已登录：上传成功后标记已同步；失败保留本地并提示
     * 上传**原图不压缩**（原图更清晰，试穿生成效果也更好）；
     * 仅当原图特别大（>15MB，几乎不可能）时才压一下防止超时。
     */
    fun syncModelPhotoToCloud() {
        val ctx = getApplication<Application>()
        val path = ModelPhotoStore.getPath(ctx) ?: return
        if (!cloud.isLoggedIn) {
            _modelSyncMessage.value = "已保存到本地，登录云同步后可跨设备使用"
            return
        }
        if (_modelUploading.value) return
        viewModelScope.launch {
            _modelUploading.value = true
            _modelSyncMessage.value = "正在把模特照片同步到云端…"
            try {
                val src = java.io.File(path)
                // 「上传原图」开关：默认开 → 直接传原图（更清晰）；关 → 为了省流量压缩到 1600
                val uploadPath = if (ModelPhotoStore.isUploadOriginal(ctx)) {
                    if (src.length() > 15_000_000) {
                        // 极端超大原图才压到 2048，避免请求超时
                        val b64 = com.mohuan.app.ai.ImageBase64.encode(path, maxDim = 2048, quality = 92)
                        if (b64 != null) {
                            val tmp = java.io.File(ctx.filesDir, "model_photos/model_upload.jpg")
                            tmp.writeBytes(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP))
                            tmp.absolutePath
                        } else path
                    } else path
                } else {
                    val b64 = com.mohuan.app.ai.ImageBase64.encode(path, maxDim = 1600, quality = 88)
                    if (b64 != null) {
                        val tmp = java.io.File(ctx.filesDir, "model_photos/model_upload.jpg")
                        tmp.writeBytes(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP))
                        tmp.absolutePath
                    } else path
                }
                val err = cloud.modelPhoto.upload(uploadPath)
                if (err == null) {
                    ModelPhotoStore.setCloudSynced(ctx, true)
                    _modelCloudSynced.value = true
                    _modelSyncMessage.value = "模特照片已同步到云端"
                } else {
                    ModelPhotoStore.setCloudSynced(ctx, false)
                    _modelCloudSynced.value = false
                    _modelSyncMessage.value = "上传云端失败：$err"
                }
            } catch (e: Exception) {
                _modelSyncMessage.value = "上传云端失败：${e.message ?: "未知错误"}"
            } finally {
                _modelUploading.value = false
            }
        }
    }

    /**
     * 从云端恢复模特底图（登录后/启动时调用）：
     * 云端有底图且本地没有（或本地版本较旧/未同步）→ 下载覆盖本地。
     * 返回 true 表示恢复成功。
     */
    fun restoreModelPhotoFromCloud() {
        val ctx = getApplication<Application>()
        if (!cloud.isLoggedIn) return
        if (_modelUploading.value) return
        viewModelScope.launch {
            try {
                val local = ModelPhotoStore.getPath(ctx)
                // 本地已有且已同步 → 无需恢复
                if (local != null && ModelPhotoStore.isCloudSynced(ctx)) return@launch
                // 本地有但未同步（上传失败过）→ 先尝试上传本地
                if (local != null && !ModelPhotoStore.isCloudSynced(ctx)) {
                    syncModelPhotoToCloud()
                    return@launch
                }
                // 本地没有 → 从云端下载
                val dst = ModelPhotoStore.localFile(ctx)
                val ok = cloud.modelPhoto.download(dst)
                if (ok) {
                    ModelPhotoStore.saveFromBytes(ctx, dst.readBytes())
                    refreshTryOnState()
                    _modelSyncMessage.value = "已从云端恢复模特照片"
                }
            } catch (e: Exception) {
                // 静默失败，不影响使用
            }
        }
    }

    /** 清除模特底图提示 */
    fun clearModelBgError() {
        _modelBgError.value = null
    }

    /** 清除模特底图同步提示 */
    fun clearModelSyncMessage() {
        _modelSyncMessage.value = null
    }

    /**
     * 「模特试穿」：把一套搭配穿到模特身上。
     *
     * 流程：检查模特底图 → 查缓存（同一套搭配不重复生成）→ 扣每日次数 → 调图生图合成 → 存缓存。
     *
     * @param cacheName  这套搭配的指纹（衣物 id 排序拼成），用于缓存与去重
     * @param items      这套搭配的衣物（photoPath 与「角色-类型」描述，按内搭/上装/外套/下装/连衣裙/鞋/配饰顺序）
     */
    fun tryOnOutfit(
        cacheName: String,
        items: List<Pair<String, String>>,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val ctx = getApplication<Application>()
        // 已有缓存：直接返回，不消耗次数
        _tryOnResults.value[cacheName]?.let { path ->
            onResult(true, path)
            return
        }
        // 内存没命中 → 再从本地 tryon_cache 扫一遍（万一内存丢过），命中同样不扣次数
        loadTryOnResultsFromDisk()
        _tryOnResults.value[cacheName]?.let { path ->
            onResult(true, path)
            return
        }
        val modelPath = ModelPhotoStore.getPath(ctx)
        if (modelPath == null) {
            val msg = "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图"
            setTryOnError(cacheName, msg)
            onResult(false, msg)
            return
        }
        if (TryOnQuota.remaining(ctx) <= 0) {
            val msg = "今日试穿次数已用完（每天 ${TryOnQuota.MAX_PER_DAY} 次），明天再来吧"
            setTryOnError(cacheName, msg)
            onResult(false, msg)
            return
        }
        if (_tryOnGenerating.value != null) {
            onResult(false, null)
            return
        }
        _tryOnGenerating.value = cacheName
        setTryOnError(cacheName, null)
        viewModelScope.launch {
            try {
                val saveDir = java.io.File(ctx.filesDir, "tryon_cache")
                val result = tryOnGen.generate(modelPath, items, saveDir, cacheName)
                if (result != null) {
                    // 成功后扣次数 + 记缓存
                    TryOnQuota.consume(ctx)
                    _tryOnRemaining.value = TryOnQuota.remaining(ctx)
                    pushTryOnQuotaToCloud()
                    _tryOnResults.value = _tryOnResults.value + (cacheName to result)
                    onResult(true, result)
                } else {
                    val msg = tryOnGen.lastError ?: "试穿生成失败，请稍后重试"
                    setTryOnError(cacheName, msg)
                    onResult(false, msg)
                }
            } catch (e: Exception) {
                val msg = "试穿生成失败：${e.message ?: "未知错误"}"
                setTryOnError(cacheName, msg)
                onResult(false, msg)
            } finally {
                _tryOnGenerating.value = null
            }
        }
    }

    /**
     * 「重新生成」模特试穿：忽略缓存、重新调接口生成一张（消耗 1 次每日次数）。
     * 生成中的状态同样通过 [tryOnGenerating] 反馈，结果覆盖旧的试穿图。
     */
    fun regenerateTryOn(
        cacheName: String,
        items: List<Pair<String, String>>,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val ctx = getApplication<Application>()
        val modelPath = ModelPhotoStore.getPath(ctx)
        if (modelPath == null) {
            val msg = "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图"
            setTryOnError(cacheName, msg)
            onResult(false, msg)
            return
        }
        if (TryOnQuota.remaining(ctx) <= 0) {
            val msg = "今日试穿次数已用完（每天 ${TryOnQuota.MAX_PER_DAY} 次），明天再来吧"
            setTryOnError(cacheName, msg)
            onResult(false, msg)
            return
        }
        if (_tryOnGenerating.value != null) {
            onResult(false, null)
            return
        }
        _tryOnGenerating.value = cacheName
        setTryOnError(cacheName, null)
        viewModelScope.launch {
            try {
                val saveDir = java.io.File(ctx.filesDir, "tryon_cache")
                // 重新生成：用带时间戳的缓存名，绕过旧缓存并生成新文件
                val newCacheName = "${cacheName}_${System.currentTimeMillis()}"
                val result = tryOnGen.generate(modelPath, items, saveDir, newCacheName)
                if (result != null) {
                    TryOnQuota.consume(ctx)
                    _tryOnRemaining.value = TryOnQuota.remaining(ctx)
                    pushTryOnQuotaToCloud()
                    _tryOnResults.value = _tryOnResults.value + (cacheName to result)
                    // 清理旧的缓存文件（避免 tryon_cache 越积越多）
                    runCatching {
                        val old = java.io.File(saveDir, "$cacheName.jpg")
                        if (old.exists()) old.delete()
                    }
                    onResult(true, result)
                } else {
                    val msg = tryOnGen.lastError ?: "试穿生成失败，请稍后重试"
                    setTryOnError(cacheName, msg)
                    onResult(false, msg)
                }
            } catch (e: Exception) {
                val msg = "试穿生成失败：${e.message ?: "未知错误"}"
                setTryOnError(cacheName, msg)
                onResult(false, msg)
            } finally {
                _tryOnGenerating.value = null
            }
        }
    }

    /** 清除试穿失败提示 */
    fun clearTryOnError() {
        _tryOnError.value = emptyMap()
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
            } else {
                // 已登录且有效：从云端恢复「穿着记录 / 计划购买清单 / 出行计划 / 形象诊断」（重装/换手机后自动找回）
                restoreUserDataFromCloud()
                // 合并当日已用试穿次数（防卸载重装后从 10 重新计）
                mergeTryOnQuotaFromCloud()
            }
            _loginVerified.value = true
        }
    }

    // ============ 穿着记录 / 计划清单 / 出行计划 的云端同步 ============

    /** 是否正在同步用户附加数据 */
    private val _userDataSyncing = MutableStateFlow(false)
    val userDataSyncing: StateFlow<Boolean> = _userDataSyncing.asStateFlow()

    /**
     * 把「穿着记录 / 计划购买清单 / 出行计划」整体上传云端。
     * 本地每次改动后调用；未登录时静默跳过。
     */
    fun pushUserDataToCloud() {
        if (!cloud.isLoggedIn) return
        viewModelScope.launch {
            _userDataSyncing.value = true
            try {
                // 1) 穿着记录 + 单件价格（价格随记录一起同步）
                val priceMap = repo.getAll().mapNotNull { it -> if (it.price > 0) it.id to it.price else null }.toMap()
                runCatching { cloud.userData.pushWearRecords(recordRepo.getAll(), priceMap) }
                // 1.5) 形象诊断（色彩季型/体型/脸型）
                runCatching { pushDiagnosisToCloud() }
                // 2) 计划购买清单（含图片 base64）
                val wishes = wishRepo.getAll()
                val photoMap = HashMap<Long, String>()
                for (w in wishes) {
                    CloudUserData.readImageB64(w.photoPath)?.let { photoMap[w.id] = it }
                    CloudUserData.readImageB64(w.tryOnPath)?.let { photoMap[-w.id] = it }
                }
                runCatching { cloud.userData.pushWishList(wishes, photoMap) }
                // 3) 出行计划
                runCatching { cloud.userData.pushTravelPlans(SavedTravelPlanStore.loadAll(getApplication())) }
            } finally {
                _userDataSyncing.value = false
            }
        }
    }

    /**
     * 从云端恢复「穿着记录 / 计划购买清单 / 出行计划」：
     * 只补本地没有的（按 id 去重），不覆盖本地已有数据。
     */
    private fun restoreUserDataFromCloud() {
        if (!cloud.isLoggedIn) return
        viewModelScope.launch {
            try {
                // 0) 单件价格（随穿着记录同步）：云端有 → 写回本地衣物价格
                runCatching {
                    val cloudPrices = cloud.userData.pullItemCosts()
                    if (cloudPrices.isNotEmpty()) {
                        for (item in repo.getAll()) {
                            val cp = cloudPrices[item.id]
                            if (cp != null && cp > 0 && (item.price <= 0.0 || item.price != cp)) {
                                repo.update(item.copy(price = cp))
                            }
                        }
                    }
                }
                // 0.5) 形象诊断（色彩季型/体型/脸型 + 肤色照）：本地没有时才用云端的
                runCatching {
                    if (!_diagnosis.value.any) {
                        val pd = cloud.userData.pullDiagnosis()
                        if (pd != null) {
                            val d = ImageDiagnosis.fromJson(pd.first)
                            if (d.any) {
                                ImageDiagnosis.save(getApplication(), d)
                                _diagnosis.value = d
                                // 肤色照写回本地
                                pd.second?.let { b64 ->
                                    val path = CloudUserData.writeImageB64(getApplication(), b64, "skin")
                                    if (path.isNotBlank()) {
                                        val dir = java.io.File(getApplication<Application>().filesDir, "diagnosis_photos")
                                        dir.mkdirs()
                                        runCatching { java.io.File(path).copyTo(java.io.File(dir, "skin_restored.jpg"), true) }
                                    }
                                }
                            }
                        }
                    }
                }
                // 1) 穿着记录
                val cloudRecords = runCatching { cloud.userData.pullWearRecords() }.getOrDefault(emptyList())
                if (cloudRecords.isNotEmpty()) {
                    val localIds = recordRepo.getAll().map { it.id }.toSet()
                    val localKeys = recordRepo.getAll().map { "${it.date}|${it.itemIds}" }.toSet()
                    for (r in cloudRecords) {
                        if (r.id !in localIds && "${r.date}|${r.itemIds}" !in localKeys) {
                            runCatching { recordRepo.insertIfAbsent(r) }
                        }
                    }
                }
                // 2) 计划购买清单
                val cloudWishes = runCatching { cloud.userData.pullWishList() }.getOrDefault(emptyList())
                if (cloudWishes.isNotEmpty()) {
                    val ctx = getApplication<Application>()
                    val localWishes = wishRepo.getAll()
                    val localKeys = localWishes.map { "${it.name}|${it.createdAt}" }.toSet()
                    var maxId = localWishes.maxOfOrNull { it.id } ?: 0
                    for (o in cloudWishes) {
                        val name = o.optString("name", "")
                        val createdAt = o.optLong("createdAt", 0)
                        if ("$name|$createdAt" in localKeys) continue
                        maxId++
                        val photo = CloudUserData.writeImageB64(ctx, o.optString("photoB64", ""), "wish_photo")
                        val tryOn = CloudUserData.writeImageB64(ctx, o.optString("tryOnB64", ""), "wish_tryon")
                        runCatching {
                            wishRepo.add(
                                WishItem(
                                    id = 0,
                                    name = name,
                                    category = o.optString("category", ""),
                                    subtype = o.optString("subtype", ""),
                                    color = o.optString("color", ""),
                                    note = o.optString("note", ""),
                                    photoPath = photo,
                                    tryOnPath = tryOn,
                                    purchased = o.optBoolean("purchased", false),
                                    createdAt = if (createdAt > 0) createdAt else System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
                // 3) 出行计划
                val cloudPlans = runCatching { cloud.userData.pullTravelPlans() }.getOrDefault(emptyList())
                if (cloudPlans.isNotEmpty()) {
                    val ctx = getApplication<Application>()
                    val localPlans = SavedTravelPlanStore.loadAll(ctx)
                    val localKeys = localPlans.map { "${it.city}|${it.startDate}|${it.endDate}" }.toSet()
                    val toAdd = cloudPlans.filter { "${it.city}|${it.startDate}|${it.endDate}" !in localKeys }
                    if (toAdd.isNotEmpty()) {
                        SavedTravelPlanStore.saveAll(ctx, localPlans + toAdd)
                        refreshSavedTravelPlans()
                    }
                }
            } catch (e: Exception) {
                // 静默失败，下次再试
            }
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

    private fun observeRecordsAndWish() {
        viewModelScope.launch {
            recordRepo.observeAll().collect { _wearRecords.value = it }
        }
        viewModelScope.launch {
            wishRepo.observeAll().collect { _wishList.value = it }
        }
    }

    // ============ 穿着记录 / 闲置率统计 ============

    /**
     * 记录今天穿了这套搭配：把搭配里的衣物都记为今天穿过。
     * @param itemIds 这套搭配的衣物 id
     */
    fun recordWear(itemIds: List<Long>, outfitName: String = "", onDone: (Boolean) -> Unit = {}) {
        if (itemIds.isEmpty()) {
            onDone(false)
            return
        }
        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        viewModelScope.launch {
            try {
                recordRepo.add(
                    OutfitRecord(
                        itemIds = itemIds.joinToString(","),
                        date = date,
                        outfitName = outfitName
                    )
                )
                onDone(true)
                pushUserDataToCloud()
            } catch (e: Exception) {
                onDone(false)
            }
        }
    }

    /** 删除一条穿着记录 */
    fun deleteWearRecord(id: Long) {
        viewModelScope.launch { recordRepo.deleteById(id) }
    }

    /**
     * 取消「今天穿这套」：把今天包含这些衣物 id 的记录删掉。
     * 仅在卡片显示「今天已穿」时调用（即今天确实记录过这套）。
     */
    fun removeWearToday(itemIds: List<Long>, onDone: (Boolean) -> Unit = {}) {
        if (itemIds.isEmpty()) {
            onDone(false)
            return
        }
        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        viewModelScope.launch {
            try {
                val all = recordRepo.getAll()
                val targetIds = itemIds.toSet()
                all.filter { it.date == date && it.idList().toSet() == targetIds }
                    .forEach { recordRepo.deleteById(it.id) }
                onDone(true)
            } catch (e: Exception) {
                onDone(false)
            }
        }
    }

    /**
     * 某件衣物最近一次穿着日期（yyyy-MM-dd），从未穿过返回 null。
     * 遍历记录逐条查（记录量不大，直接算即可）。
     */
    fun lastWornDate(itemId: Long, records: List<OutfitRecord> = _wearRecords.value): String? {
        return records.firstOrNull { it.idList().contains(itemId) }?.date
    }

    /** 某件衣物累计穿过次数 */
    fun wornCount(itemId: Long, records: List<OutfitRecord> = _wearRecords.value): Int =
        records.count { it.idList().contains(itemId) }

    /** 衣橱里「暂不推荐」的衣物数量提示（切换后调用） */
    fun toggleExcluded(item: ClothingItem) {
        updateItem(item.copy(excluded = !item.excluded))
    }

    // ============ 计划购买清单 ============

    fun addWishItem(item: WishItem, onDone: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = wishRepo.add(item)
            onDone(id)
            pushUserDataToCloud()
        }
    }

    fun updateWishItem(item: WishItem) {
        viewModelScope.launch {
            wishRepo.update(item)
            pushUserDataToCloud()
        }
    }

    fun deleteWishItem(item: WishItem) {
        viewModelScope.launch {
            wishRepo.deleteById(item.id)
            PhotoStore.deleteImage(item.photoPath)
            if (item.tryOnPath.isNotBlank()) PhotoStore.deleteImage(item.tryOnPath)
            pushUserDataToCloud()
        }
    }

    // ============ 出行规划 ============

    /**
     * 生成出行规划：
     * 1. 搜城市拿到经纬度
     * 2. 取该城市从出发日到今天起 N 天的逐日天气预报（Open-Meteo 最多 16 天）
     * 3. 交给 [TravelPlanner] 按天数/天气/行李箱容量生成携带清单 + 搭配 + 特别推荐
     */
    fun planTravel(
        city: String,
        startDate: String,
        endDate: String,
        pref: TripPref = TripPref.GENERAL,
        shuffle: Boolean = false,
        selectedItemIds: List<Long> = travelSelectedIds
    ) {
        travelParams = TravelQuery(city, startDate, endDate, pref)
        travelSelectedIds = selectedItemIds.distinct()
        viewModelScope.launch {
            _travelLoading.value = true
            _travelError.value = null
            try {
                val geo = runCatching { weatherService.searchCity(city) }.getOrNull()?.firstOrNull()
                if (geo == null) {
                    _travelError.value = "没找到城市「$city」，请检查城市名（如：三亚、哈尔滨）"
                    _travelPlan.value = null
                    return@launch
                }
                val pureName = geo.cityName.split(Regex("\\s+")).first()
                // 出行天数
                val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                val startMs = runCatching { sdf.parse(startDate)?.time }.getOrNull()
                val endMs = runCatching { sdf.parse(endDate)?.time }.getOrNull()
                val days = if (startMs != null && endMs != null && endMs >= startMs) {
                    ((endMs - startMs) / (24 * 3600 * 1000L)).toInt() + 1
                } else 1
                // 取该城市未来 16 天逐日预报（不依赖出发日与今天的关系，直接按今天起全部发出，再截取）
                val all = runCatching { weatherService.getDailyForecast(geo.latitude, geo.longitude, 16) }
                    .getOrDefault(emptyList())
                // 从 all 里取出发日~返程日范围内的日期
                val startKey = startDate.trim()
                val endKey = endDate.trim()
                val inRange = all.filter { it.date >= startKey && it.date <= endKey }
                val daysWeather: List<TravelDay> = if (inRange.isNotEmpty()) inRange
                else all.take(days).ifEmpty { all.take(1) }
                val plan = travelPlanner.plan(
                    city = pureName,
                    startDate = startDate,
                    endDate = endDate,
                    wardrobe = _wardrobe.value,
                    daysWeather = daysWeather,
                    pref = pref,
                    shuffle = shuffle,
                    selectedItemIds = travelSelectedIds,
                    avoidedIds = travelAvoidedIds.toList()
                )
                _travelPlan.value = plan
            } catch (e: Exception) {
                _travelError.value = "生成出行规划失败：${e.message ?: "请稍后重试"}"
            } finally {
                _travelLoading.value = false
            }
        }
    }

    /** 出行规划「换一批」：同样的城市/日期/偏好重新生成 */
    fun refreshTravelPlan() {
        val p = travelParams ?: return
        planTravel(p.city, p.startDate, p.endDate, p.pref, shuffle = true)
    }

    /** 清除出行规划结果 */
    fun clearTravelPlan() {
        _travelPlan.value = null
        _travelError.value = null
        _travelLoading.value = false
        travelParams = null
        travelSelectedIds = emptyList()
        travelAvoidedIds = emptySet()
    }

    // ============ 出行计划保存 / 生效 / 回避 ============

    /** 刷新已保存的出行计划列表，并重新判定当前「生效中」的计划 */
    fun refreshSavedTravelPlans() {
        val ctx = getApplication<Application>()
        val plans = SavedTravelPlanStore.loadAll(ctx)
        _savedTravelPlans.value = plans
        val today = SavedTravelPlanStore.todayStr()
        val currentCity = _weather.value?.cityName
        val active = plans.firstOrNull { p ->
            today >= p.startDate && today <= p.endDate &&
                SavedTravelPlanStore.cityMatches(currentCity, p.city)
        }
        _activeTravelPlan.value = active
    }

    /**
     * 把当前生成的出行规划保存为「生效计划」：
     * 计划日期内 + 定位到计划城市 → 主页穿搭推荐只使用计划携带的衣物。
     */
    fun saveTravelPlan(plan: TravelPlan) {
        val ctx = getApplication<Application>()
        // 快照携带清单（品类 + 单品）
        val packing = plan.packingList.map { pc ->
            SavedTravelPlanStore.PackingGroup(
                category = pc.category,
                items = pc.items.map { pi ->
                    SavedTravelPlanStore.PackingEntry(
                        itemId = pi.item.id,
                        label = listOf(pi.item.subtype.ifBlank { pi.item.category }, pi.item.color).joinToString(" · "),
                        photoPath = pi.item.photoPath
                    )
                }
            )
        }
        val allIds = plan.packingList.flatMap { pc -> pc.items.map { it.item.id } }.distinct()
        val saved = SavedTravelPlanStore.SavedPlan(
            id = System.currentTimeMillis(),
            city = plan.city,
            startDate = plan.startDate,
            endDate = plan.endDate,
            planItemIds = allIds,
            avoidedIds = travelAvoidedIds.toList(),
            packingSnapshot = packing
        )
        SavedTravelPlanStore.upsert(ctx, saved)
        refreshSavedTravelPlans()
        pushUserDataToCloud()
    }

    /** 删除已保存的出行计划：删除后不再限制主页推荐 */
    fun deleteSavedTravelPlan(planId: Long) {
        val ctx = getApplication<Application>()
        SavedTravelPlanStore.delete(ctx, planId)
        refreshSavedTravelPlans()
        pushUserDataToCloud()
        // 如果删的是当前生效计划，立即用全衣橱重新推荐
        if (_activeTravelPlan.value == null) refreshRecommendation()
    }

    /** 本次出行规划中「回避」的衣物 id（生成时传入 TravelPlanner） */
    private var travelAvoidedIds: Set<Long> = emptySet()

    /**
     * 出行计划里对某件衣物点「回避」：
     * 把该衣物加入回避集合并重新生成携带清单（系统自动换成其它衣物）。
     */
    fun avoidTravelItem(itemId: Long) {
        travelAvoidedIds = travelAvoidedIds + itemId
        val p = travelParams ?: return
        planTravel(p.city, p.startDate, p.endDate, p.pref, shuffle = false)
    }

    /** 取消某件衣物的「回避」 */
    fun unAvoidTravelItem(itemId: Long) {
        travelAvoidedIds = travelAvoidedIds - itemId
        val p = travelParams ?: return
        planTravel(p.city, p.startDate, p.endDate, p.pref, shuffle = false)
    }

    /** 当前正在生效计划时，主页推荐只使用计划携带的衣物 */
    private fun activePlanWardrobe(): List<ClothingItem> {
        val active = _activeTravelPlan.value ?: return _wardrobe.value
        val allowed = active.planItemIds.toSet() - active.avoidedIds.toSet()
        if (allowed.isEmpty()) return _wardrobe.value
        return _wardrobe.value.filter { it.id in allowed }
    }

    /// ============ 截图试同款 ============

    /** 选择/上传截图后：保存到本地 → 调视觉模型识别里面有哪些衣物（单件/一套） */
    fun recognizeScreenshot(uri: android.net.Uri) {
        val ctx = getApplication<Application>()
        val saved = runCatching { PhotoStore.saveImage(ctx, uri) }.getOrNull()
        if (saved == null || !java.io.File(saved).exists()) {
            _screenshotError.value = "截图保存失败，请重试"
            return
        }
        screenshotPath = saved
        _screenshotItems.value = emptyList()
        _screenshotTryOnResult.value = null
        _screenshotTryOnError.value = null
        _screenshotError.value = null
        _screenshotRecognizing.value = true
        viewModelScope.launch {
            try {
                val items = screenshotRecognizer.recognize(saved)
                _screenshotItems.value = items
                if (items.isEmpty()) {
                    _screenshotError.value = screenshotRecognizer.lastError ?: "没有识别出截图里的衣物"
                }
            } catch (e: Exception) {
                _screenshotError.value = "识别失败：${e.message ?: "未知错误"}"
            } finally {
                _screenshotRecognizing.value = false
            }
        }
    }

    /** 当前截图路径（用于加入计划清单时裁剪衣物图） */
    fun screenshotPathSnapshot(): String? = screenshotPath

    /** 把截图里的某件衣物按位置裁剪成图片（加入计划清单时用） */
    suspend fun cropPathFor(screenshotPath: String, item: ScreenshotItem?): String? {
        if (item == null || screenshotPath.isBlank()) return null
        return cropFromScreenshot(screenshotPath, item)
    }

    // ============ 个人形象诊断 ============

    /** 刷新本地诊断（界面进入时也可直接 collect diagnosis） */
    fun refreshDiagnosis() {
        _diagnosis.value = ImageDiagnosis.load(getApplication())
    }

    /**
     * 色彩季型诊断：分析一张肤色照片（前置摄像头拍的素颜照），本地算 Lab → 12 季型。
     * @param path 照片本地路径
     */
    fun diagnoseSeason(path: String) {
        viewModelScope.launch {
            _diagnosisBusy.value = true
            _diagnosisError.value = null
            try {
                val ctx = getApplication<Application>()
                val saved = withContext(Dispatchers.IO) { ImageDiagnosis.savePhoto(ctx, path) }
                val read = withContext(Dispatchers.IO) { ImageDiagnosis.analyzeSkin(saved.ifBlank { path }) }
                if (!read.ok) {
                    _diagnosisError.value = "没识别到合适的肤色区域，请换一张光线充足、脸部在画面中间的照片"
                    return@launch
                }
                val season = ImageDiagnosis.classifySeason(read)
                val cur = _diagnosis.value
                val next = cur.copy(
                    seasonType = season.label,
                    skinL = read.L, skinA = read.a, skinB = read.b,
                    updatedAt = System.currentTimeMillis()
                )
                saveDiagnosis(next)
            } catch (e: Exception) {
                _diagnosisError.value = "肤色分析失败：${e.message ?: "请重试"}"
            } finally {
                _diagnosisBusy.value = false
            }
        }
    }

    /**
     * 身体数据诊断（新版）：
     * - 优先用围度（胸围/腰围/臀围/肩宽）自动判体型；
     * - 围度没填或不够时，退回「肩/腰/臀观感三选」判型；
     * - 身高体重可选。
     */
    fun diagnoseBody(
        heightCm: Int,
        weightKg: Int,
        chestCm: Int,
        waistCm: Int,
        hipCm: Int,
        shoulderCm: Int,
        shoulder: Int = 0,
        waistSense: Int = 0,
        hipSense: Int = 0
    ) {
        val m = ImageDiagnosis.Measurements(chestCm, waistCm, hipCm, shoulderCm)
        val type = ImageDiagnosis.classifyBodyByMeasure(m)
            ?: ImageDiagnosis.classifyBody(shoulder, waistSense, hipSense)
        val next = _diagnosis.value.copy(
            bodyType = type.label,
            heightCm = heightCm,
            weightKg = weightKg,
            chestCm = chestCm,
            waistCm = waistCm,
            hipCm = hipCm,
            shoulderCm = shoulderCm,
            updatedAt = System.currentTimeMillis()
        )
        saveDiagnosis(next)
    }

    /** 兼容旧版三选调用（无围度） */
    fun diagnoseBody(heightCm: Int, weightKg: Int, shoulder: Int, waist: Int, hip: Int) {
        diagnoseBody(heightCm, weightKg, 0, 0, 0, 0, shoulder, waist, hip)
    }

    /** 脸型诊断：用视觉模型识别一张正面脸部照（失败返回 null，界面可让用户手动选） */
    fun diagnoseFace(photoPath: String, onResult: (String?) -> Unit = {}) {
        viewModelScope.launch {
            _diagnosisBusy.value = true
            _diagnosisError.value = null
            try {
                val b64 = ImageBase64.encode(photoPath, maxDim = 1024, quality = 88)
                if (b64 == null) {
                    _diagnosisError.value = "照片读取失败，请换一张"
                    onResult(null)
                    return@launch
                }
                val sys = "你是脸型分析专家。只输出一个词：鹅蛋脸、圆脸、方脸、长脸、心形脸、菱形脸 之一，不要解释。"
                val user = "请判断这张正面照片的脸型，只回答上述六个词之一。"
                val reply = runCatching { HunyuanClient().chatWithImage(sys, userText = user, imageBase64 = b64) }
                    .getOrNull() ?: ""
                val matched = ImageDiagnosis.FaceShape.entries.firstOrNull { reply.contains(it.label) }
                if (matched != null) {
                    val next = _diagnosis.value.copy(
                        faceShape = matched.label,
                        updatedAt = System.currentTimeMillis()
                    )
                    saveDiagnosis(next)
                    onResult(matched.label)
                } else {
                    // AI 没识别出来：返回 null，界面改为手动选择
                    onResult(null)
                }
            } catch (e: Exception) {
                onResult(null)
            } finally {
                _diagnosisBusy.value = false
            }
        }
    }

    /** 手动设置脸型（AI 识别失败/用户手动改） */
    fun setFaceShape(label: String) {
        saveDiagnosis(_diagnosis.value.copy(faceShape = label, updatedAt = System.currentTimeMillis()))
    }

    /** 手动设置季型/体型（可选，用户可自行覆盖） */
    fun setSeasonType(label: String) {
        saveDiagnosis(_diagnosis.value.copy(seasonType = label, updatedAt = System.currentTimeMillis()))
    }

    fun setBodyType(label: String) {
        saveDiagnosis(_diagnosis.value.copy(bodyType = label, updatedAt = System.currentTimeMillis()))
    }

    /** 保存诊断到本地 + 推送云端（需登录；未登录静默跳过） */
    private fun saveDiagnosis(next: ImageDiagnosis.Diagnosis) {
        val ctx = getApplication<Application>()
        ImageDiagnosis.save(ctx, next)
        _diagnosis.value = next
        pushDiagnosisToCloud()
    }

    /** 设置某件衣物的价格（元），用于单次穿着成本；0 = 清除 */
    fun updateItemPrice(item: ClothingItem, price: Double) {
        viewModelScope.launch {
            val p = if (price > 0) price else 0.0
            repo.update(item.copy(price = p, dirty = if (item.cloudId > 0) true else item.dirty))
            // 价格同步云端（随穿着记录 JSON 的 itemCosts 一起）
            pushUserDataToCloud()
        }
    }

    /** 单件衣物的穿着次数 */
    fun wearCountOf(itemId: Long, records: List<OutfitRecord>): Int {
        return records.count { it.idList().contains(itemId) }
    }

    /** 单次穿着成本 cost-per-wear：价格 ÷ 穿着次数；未填价格或没穿过 → null */
    fun costPerWear(item: ClothingItem, records: List<OutfitRecord>): Double? {
        if (item.price <= 0.0) return null
        val n = wearCountOf(item.id, records)
        if (n <= 0) return null
        return item.price / n
    }

    /** 清除全部诊断 */
    fun clearDiagnosis() {
        val ctx = getApplication<Application>()
        ImageDiagnosis.clear(ctx)
        _diagnosis.value = ImageDiagnosis.Diagnosis()
        pushDiagnosisToCloud()
    }

    /** 上传形象诊断到云端（含肤色照） */
    fun pushDiagnosisToCloud() {
        if (!cloud.isLoggedIn) return
        viewModelScope.launch {
            try {
                val d = _diagnosis.value
                val json = ImageDiagnosis.toJson(d)
                // 找最近的肤色照片一并上传（≤1 张）
                val dir = java.io.File(getApplication<Application>().filesDir, "diagnosis_photos")
                val latestPhoto = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }
                    ?.maxByOrNull { it.lastModified() }
                val b64 = latestPhoto?.let { CloudUserData.readImageB64(it.absolutePath) }
                cloud.userData.pushDiagnosis(json, b64)
            } catch (e: Exception) {
                // 静默失败，下次保存时再试
            }
        }
    }

    /** 上传当日已用试穿次数到云端（防卸载重装后重置） */
    fun pushTryOnQuotaToCloud() {
        if (!cloud.isLoggedIn) return
        viewModelScope.launch {
            try {
                val snap = TryOnQuota.snapshot(getApplication()) ?: return@launch
                val ok = cloud.userData.pushTryOnQuota(snap.first, snap.second)
                if (ok) TryOnQuota.clearPending(getApplication())
            } catch (e: Exception) {
                // 静默：下次再传
            }
        }
    }

    /** 从云端合并当日已用试穿次数（启动/登录后调用） */
    private fun mergeTryOnQuotaFromCloud() {
        if (!cloud.isLoggedIn) return
        viewModelScope.launch {
            try {
                val remote = cloud.userData.pullTryOnQuota() ?: return@launch
                TryOnQuota.mergeFromCloud(getApplication(), remote.first, remote.second)
                _tryOnRemaining.value = TryOnQuota.remaining(getApplication())
            } catch (e: Exception) {
                // 静默
            }
        }
    }

    /** 清除截图试同款的状态（关闭弹窗/换一张） */
    fun clearScreenshotState() {
        screenshotPath = null
        _screenshotItems.value = emptyList()
        _screenshotRecognizing.value = false
        _screenshotError.value = null
        _screenshotTryOnResult.value = null
        _screenshotTryOnError.value = null
        _screenshotMatchedOutfits.value = emptyList()
        clearShotMatchedTryOn()
    }

    /**
     * 截图试穿：把选中的截图单品穿到自己身上；
     * @param selectedItems      要来自截图的单品（整套试穿时是全部）
     * @param tryMode            试穿范围描述，如「整套试穿」「只试穿上衣」
     * @param wardrobeItems      配合的衣橱衣物（可为空）
     */
    fun tryOnScreenshot(
        selectedItems: List<ScreenshotItem>,
        tryMode: String,
        wardrobeItems: List<ClothingItem>
    ) {
        val ctx = getApplication<Application>()
        if (!ModelPhotoStore.hasModel(ctx)) {
            _screenshotTryOnError.value = "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图"
            return
        }
        // 如果截图里有多个识别项而用户只选了其中一件：把未选中的项也作为「背景搭配」传入，避免整套截图被乱套
        val shotItems = _screenshotItems.value
        if (shotItems.size > 1 && selectedItems.size == 1 && wardrobeItems.isEmpty()) {
            // 未选其他项 → 由提示语说明：只换这一件，其他部位保持底图
        }
        val shot = screenshotPath
        if (shot == null) {
            _screenshotTryOnError.value = "请先上传一张截图"
            return
        }
        val modelPath = ModelPhotoStore.getPath(ctx)
        if (modelPath == null) {
            _screenshotTryOnError.value = "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图"
            return
        }
        if (selectedItems.isEmpty()) {
            _screenshotTryOnError.value = "请至少选择一件要试穿的衣物"
            return
        }
        if (_screenshotTryOnGenerating.value) return
        if (TryOnQuota.remaining(ctx) <= 0) {
            _screenshotTryOnError.value = "今日试穿次数已用完（每天 ${TryOnQuota.MAX_PER_DAY} 次），明天再来吧"
            return
        }
        _screenshotTryOnGenerating.value = true
        _screenshotTryOnError.value = null
        _screenshotTryOnResult.value = null
        _screenshotMatchedOutfits.value = emptyList()

        // 组装参考图：截图本身（作为截图中衣物的参考）+ 截图单品裁剪图 + 衣橱配合单品
        viewModelScope.launch {
            android.util.Log.d("MohuanTryOn", "截图试穿开始：selected=${selectedItems.map { "${it.category}/${it.name}/${it.color}" }}")
            // 截图衣物「是否要完整展示在最外层」的说明（毛衣不套外套、马甲穿最外）
            val outerHint = buildString {
                if (selectedItems.any { it.category == "上装" && !it.subtype.contains("马甲") && !it.subtype.contains("背心") && !it.name.contains("马甲") }) {
                    append("截图里的上装完整穿在最外层，不套外套或马甲。")
                }
                if (selectedItems.any { it.category == "上装" && (it.subtype.contains("马甲") || it.subtype.contains("背心") || it.name.contains("马甲")) }) {
                    append("截图里的马甲穿在最外层，里面配一件衣橱里的内搭。")
                }
                append("画面里只出现截图选中的衣物和衣橱搭配的单品。")
            }
            try {
                val saveDir = java.io.File(ctx.filesDir, "screenshot_tryon")
                // 自动从衣橱里挑最合适的单品补位（截图里已经有的类别不再重复补）
                val autoMatch = autoMatchWardrobeForScreenshot(
                    selectedItems = selectedItems,
                    manualWardrobe = wardrobeItems
                )
                // 按「截图衣物类型 + 当前天气 + 颜色协调」从衣橱里挑最合适的配合单品（不靠截图里配的裤子鞋子）
                val tryOnWardrobeItems = chooseBestCompanions(
                    selectedItems = selectedItems,
                    manualWardrobe = wardrobeItems,
                    w = _weather.value ?: WeatherInfo(
                        cityName = "未知", weatherDesc = "—",
                        temperature = 18.0, feelsLike = 18.0,
                        tempMin = 15.0, tempMax = 22.0, humidity = 50,
                        precipProbability = 0, weatherCode = 0
                    ),
                    wardrobe = _wardrobe.value.filter { !it.excluded }
                ).ifEmpty {
                    pickTryOnCompanions(selectedItems, autoMatch.topWardrobe.ifEmpty { autoMatch.outfits.firstOrNull()?.items?.filter { it.id > 0 } ?: emptyList() })
                }
                val finalWardrobeItems = tryOnWardrobeItems
                val wardrobePaths = mutableListOf<String>()
                val wardrobeDescs = mutableListOf<String>()
                // 衣橱里配合的衣物
                for (w in finalWardrobeItems) {
                    wardrobePaths.add(w.photoPath)
                    wardrobeDescs.add(describeWardrobeItemForTryOn(w))
                }
                // 这次要「换成」的裤子 / 鞋子描述（来自衣橱，肯定句写进试穿指令——实测有效）
                val newPantsDesc = finalWardrobeItems.firstOrNull { it.category == "下装" }?.let { item ->
                    listOfNotNull(
                        item.color.takeIf { it.isNotBlank() && it != "未识别" },
                        item.subtype.takeIf { it.isNotBlank() && it != "未细分" }
                    ).joinToString("") 
                }.orEmpty()
                val newShoesDesc = finalWardrobeItems.firstOrNull { it.category == "鞋子" }?.let { item ->
                    listOfNotNull(
                        item.color.takeIf { it.isNotBlank() && it != "未识别" },
                        item.subtype.takeIf { it.isNotBlank() && it != "未细分" }
                    ).joinToString("")
                }.orEmpty()
                android.util.Log.d("MohuanTryOn", "要换成的裤子=$newPantsDesc 鞋子=$newShoesDesc")
                val cacheName = "screenshot_${System.currentTimeMillis()}"
                // 模特底图里原来穿的衣服（用于点明「这些要被替换」——防止模型保留图1的灰裤白鞋）
                val modelOutfit = runCatching { describeModelBaseOutfit(modelPath) }.getOrNull().orEmpty()
                android.util.Log.d("MohuanTryOn", "模特底图原穿搭=$modelOutfit")
                // 用视觉模型先精确描述这次要试穿的衣服（主色/辅色/花型/领型/袖口/下摆/材质），写进试穿指令里，
                // 让生图模型照着复刻（之前只靠一块截图，花纹和配色容易走样）。
                // 只描述「截图选中的那一件」：用裁剪图（避免整张截图里裤子和鞋也被描述进去、被复制进试穿图）
                val descShotPath = selectedItems.firstOrNull()?.let { cropFromScreenshot(shot, it) } ?: shot
                val preciseDesc = runCatching { describeScreenshotItemPrecisely(descShotPath, selectedItems) }
                    .getOrNull()
                    ?.takeIf { it.length >= 12 }
                val preciseHint = if (preciseDesc.isNullOrBlank() || preciseDesc.length < 12) "" else {
                    "【这件衣服的精确描述 · 必须按此 1:1 复刻】$preciseDesc。颜色（主色+辅色/拼接色）、花型图案、领型、袖口与下摆的罗纹/拼接颜色都要与原图完全一致。"
                }
                // 试穿范围描述：整套 / 截图里的某几件
                val names = selectedItems.joinToString("、") { it.name }
                val tryModeDesc = when {
                    selectedItems.size >= 2 -> "把截图里的「$names」整套穿到模特身上。"
                    else -> "把截图里的这一件（$tryMode：$names）穿到模特身上。"
                } + preciseHint
                // 原图细节强制说明：拼色/袖子条纹/logo 这类「看起来不像整件衣服」的特征，
                // 如果不说，生图模型会把原图简化成纯色（用户反馈：EA7 卫衣的白袖子、黑色袖子、胸口 EA7 标全丢了）
                val detailHint = "\n原图上的拼色/袖子条纹/文字/Logo/拉链/抽绳/口袋都要原样保留，不要简化成纯色；原图是纯色时不要自己加拼接色块。" +
                    "\n原图是白色/浅色的衣服时，边缘暗灰是阴影，衣身/袖子/袖口/下摆都是同一个浅色。"
                // 优先用裁剪出的单品图；裁剪失败时直接用整张截图
                val crops = selectedItems.mapNotNull { cropFromScreenshot(shot, it) }
                // 调试：把最终参考图数量和描述打进 logcat（用户可反馈）
                android.util.Log.d("MohuanTryOn", "参考图: 截图款=${selectedItems.size} 裁剪=${crops.size} 衣橱=${finalWardrobeItems.size} = ${finalWardrobeItems.joinToString { "${it.category}/${it.color}${it.subtype}" }}")
                android.util.Log.d("MohuanTryOn", "裁剪路径=${crops.joinToString("|")}")

                val result = if (crops.isNotEmpty() && crops.size == selectedItems.size) {
                    // 只用裁剪出的「截图单品」图 + 衣橱配合图：不再附整张截图原图，
                    // 否则模型会照抄截图里的裤子和鞋子（用户反馈：换不同上衣都配截图里那条裤子/鞋）
                    val itemPaths = crops + wardrobePaths
                    val itemDescs = selectedItems.mapIndexed { i, it ->
                        val role = when (it.category) {
                            "上装" -> "上装"; "外套" -> "外套（最外层）"; "下装" -> "下装"
                            "连衣裙" -> "连衣裙"; "鞋子" -> "鞋子"; "配饰" -> "配饰"; else -> "衣物"
                        }
                        "${it.color}${it.name}（来自截图，完整展示在最外层）"
                    } + wardrobeDescs
                    tryOnGen.generateWithPrompt(
                        modelPath = modelPath,
                        itemPaths = itemPaths,
                        itemDescs = itemDescs,
                        saveDir = saveDir,
                        cacheName = cacheName,
                        extraPrompt = "【本次试穿范围】$tryModeDesc$outerHint$detailHint",
                        strictSingleLayer = true,
                        modelOutfit = modelOutfit,
                        newPants = newPantsDesc,
                        newShoes = newShoesDesc
                    )
                } else {
                    // 裁剪失败时用原始截图作兜底，但同样走严格模式（只出现选中的截图件 + 衣橱单品）
                    val rawItemDescs = (selectedItems.map { it ->
                        val role = when (it.category) {
                            "上装" -> "上装"; "外套" -> "外套（最外层）"; "下装" -> "下装"
                            "连衣裙" -> "连衣裙"; "鞋子" -> "鞋子"; "配饰" -> "配饰"; else -> "衣物"
                        }
                        "${it.color}${it.name}（来自截图，完整展示在最外层）"
                    }) + wardrobeDescs
                    tryOnGen.generateWithPrompt(
                        modelPath = modelPath,
                        itemPaths = listOf(shot) + wardrobePaths,
                        itemDescs = rawItemDescs,
                        saveDir = saveDir,
                        cacheName = cacheName,
                        extraPrompt = "【本次试穿范围】$tryModeDesc$outerHint$detailHint",
                        strictSingleLayer = true,
                        modelOutfit = modelOutfit,
                        newPants = newPantsDesc,
                        newShoes = newShoesDesc
                    )
                }
                if (result != null) {
                    TryOnQuota.consume(ctx)
                    _tryOnRemaining.value = TryOnQuota.remaining(ctx)
                    pushTryOnQuotaToCloud()
                    _screenshotTryOnResult.value = result
                    // 试穿成功后：给「截图里的衣物 + 衣橱里搭配好的单品」生成几套推荐搭配展示
                    _screenshotMatchedOutfits.value = autoMatch.outfits
                } else {
                    _screenshotTryOnError.value = tryOnGen.lastError ?: "试穿生成失败，请稍后重试"
                }
            } catch (e: Exception) {
                _screenshotTryOnError.value = "试穿生成失败：${e.message ?: "未知错误"}"
            } finally {
                _screenshotTryOnGenerating.value = false
            }
        }
    }

    // ============ 截图推荐搭配的「模特试穿」 ============
    /**
     * 每套推荐搭配的试穿状态：
     * - busyIndex：正在生成的是第几套（-1 = 没有在生成）→ 只有被点的那一套按钮显示「生成中」
     * - results：第几套 → 试穿图路径（每套各自保留，互不覆盖）
     * - errors：第几套 → 失败原因
     */
    private val _shotMatchedBusyIndex = MutableStateFlow(-1)
    val shotMatchedBusyIndex: StateFlow<Int> = _shotMatchedBusyIndex.asStateFlow()
    private val _shotMatchedResults = MutableStateFlow<Map<Int, String>>(emptyMap())
    val shotMatchedResults: StateFlow<Map<Int, String>> = _shotMatchedResults.asStateFlow()
    private val _shotMatchedErrors = MutableStateFlow<Map<Int, String>>(emptyMap())
    val shotMatchedErrors: StateFlow<Map<Int, String>> = _shotMatchedErrors.asStateFlow()

    /** 是否正在生成（任一推荐搭配在生成中） */
    val shotMatchedTryOnBusy: StateFlow<Boolean> get() = _shotMatchedBusyIndex
        .map { it >= 0 }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    /**
     * 对截图推荐搭配里的第 [index] 套发起模特试穿：
     * - 会把「截图款 + 该套的衣橱单品」一起送进试穿（之前只传衣橱单品，导致生成图里没有截图那件衣服）
     * - 同一套已有结果 → 直接返回，不重复扣次数
     * - 同一时刻只允许一套在生成（点别的套时提示稍候），不会三套同时开始、把次数扣光
     */
    fun tryOnMatchedOutfit(outfit: Outfit, index: Int = 0, items: List<Pair<String, String>>): String {
        val ctx = getApplication<Application>()
        // 已生成过：直接复用，不再消耗次数
        _shotMatchedResults.value[index]?.let { return it }
        if (_shotMatchedBusyIndex.value >= 0) return ""
        if (!ModelPhotoStore.hasModel(ctx)) {
            _shotMatchedErrors.value = _shotMatchedErrors.value + (index to "还没有设置模特照片，请先在「衣橱缺口页」设置模特底图")
            return ""
        }
        if (TryOnQuota.remaining(ctx) <= 0) {
            _shotMatchedErrors.value = _shotMatchedErrors.value + (index to "今日试穿次数已用完（每天 ${TryOnQuota.MAX_PER_DAY} 次），明天再来吧")
            return ""
        }

        // 组装「截图款 + 衣橱单品」的参考图：截图里选中的衣物（负面 id）也要一起送去试穿
        val shotSel = _screenshotItems.value
        val shot = screenshotPath
        val shotPairs = mutableListOf<Pair<String, String>>()
        if (shotSel.isNotEmpty() && !shot.isNullOrBlank()) {
            shotSel.take(2).forEachIndexed { i, si ->
                val crop = runCatching { cropFromScreenshotBlocking(shot, si) }.getOrNull() ?: shot
                shotPairs.add(crop to "${si.color}${si.name}（来自截图，完整展示在最外层）")
            }
        }

        _shotMatchedBusyIndex.value = index
        _shotMatchedErrors.value = _shotMatchedErrors.value - index
        val key = "__shot_match_${index}_${System.currentTimeMillis()}"
        viewModelScope.launch {
            try {
                _tryOnRemaining.value = TryOnQuota.remaining(ctx)
                val modelPath = ModelPhotoStore.getPath(ctx)
                if (modelPath == null) {
                    _shotMatchedErrors.value = _shotMatchedErrors.value + (index to "还没有设置模特照片，请先设置模特底图")
                    return@launch
                }
                val saveDir = java.io.File(ctx.filesDir, "tryon_cache")
                // 推荐这一套的衣橱单品 + 截图款一起试穿；
                // 若截图款是上装（毛衣/卫衣等），本套里的衣橱外套要剔除，避免把截图这件盖住
                val shotIsTop = shotSel.any {
                    it.category == "上装" && !(it.subtype.contains("马甲") || it.subtype.contains("背心") || it.name.contains("马甲"))
                }
                val wardrobeForThis = if (shotIsTop) {
                    items.filterNot { desc -> desc.second.contains("外套") }
                } else items
                val allItems = shotPairs + wardrobeForThis
                val modelOutfit2 = runCatching { describeModelBaseOutfit(modelPath) }.getOrNull().orEmpty()
                // 这套里的裤子 / 鞋子描述（肯定句写进指令，替换底图旧裤旧鞋）
                val pantsDesc2 = items.firstOrNull { it.second.startsWith("下装") }?.second?.substringAfter("-")?.substringBefore("（来自衣橱）").orEmpty()
                val shoesDesc2 = items.firstOrNull { it.second.startsWith("鞋子") }?.second?.substringAfter("-")?.substringBefore("（来自衣橱）").orEmpty()
                val result = if (shotPairs.isNotEmpty()) {
                    // 带截图款：用严格模式，确保截图那件衣服在最外层、不被衣橱外套盖住
                    val descs = allItems.map { it.second }
                    tryOnGen.generateWithPrompt(
                        modelPath = modelPath,
                        itemPaths = allItems.map { it.first },
                        itemDescs = descs,
                        saveDir = saveDir,
                        cacheName = key,
                        extraPrompt = "【本次试穿范围】把截图里的衣物完整穿在最外层，其余为衣橱里搭配好的单品；截图是上装时不套外套或马甲。" +
                            "\n原图的拼色、袖子条纹/文字/Logo、拉链、抽绳、口袋都要原样保留，不要简化成纯色；原图是纯色时不要自己加拼接色块。" +
                            "\n裤子/鞋子用「来自衣橱」的那条裤子/那双鞋。",
                        strictSingleLayer = true,
                        modelOutfit = modelOutfit2,
                        newPants = pantsDesc2,
                        newShoes = shoesDesc2
                    )
                } else {
                    tryOnGen.generate(modelPath, items, saveDir, key)
                }
                if (result != null) {
                    TryOnQuota.consume(ctx)
                    _tryOnRemaining.value = TryOnQuota.remaining(ctx)
                    pushTryOnQuotaToCloud()
                    _shotMatchedResults.value = _shotMatchedResults.value + (index to result)
                    _tryOnResults.value = _tryOnResults.value + (key to result)
                } else {
                    _shotMatchedErrors.value = _shotMatchedErrors.value + (index to (tryOnGen.lastError ?: "试穿生成失败，请稍后重试"))
                }
            } catch (e: Exception) {
                _shotMatchedErrors.value = _shotMatchedErrors.value + (index to ("试穿生成失败：${e.message ?: "未知错误"}"))
            } finally {
                _shotMatchedBusyIndex.value = -1
            }
        }
        return key
    }

    /** 换了新截图：清空上一张截图留下的推荐搭配试穿结果 */
    fun clearShotMatchedResultsForNewShot() {
        clearShotMatchedTryOn()
    }

    /** 清除某套推荐搭配的试穿结果（换截图时调用） */
    private fun clearShotMatchedTryOn() {
        _shotMatchedBusyIndex.value = -1
        _shotMatchedResults.value = emptyMap()
        _shotMatchedErrors.value = emptyMap()
    }

    /**
     * 决定「试穿图」里配的衣橱衣物（按截图衣物类型规则）：
     * - 截图是【毛衣/卫衣/针织衫/T恤/衬衫等上装】：不配外套（否则外套把毛衣盖住看不出效果），配下装+鞋
     * - 截图是【马甲/羽绒马甲】：配一件内搭（穿在里面）+ 下装 + 鞋，马甲穿最外面
     * - 截图是【外套】：可配内搭（显示层次，最外层仍是外套），配下装+鞋
     * - 截图是【下装】：配上装 + 鞋
     * - 截图是【鞋子】：配上装 + 下装（可选外套）
     * - 截图是【连衣裙】：配鞋 + 可选外套
     * - 整套截图（≥2 件）：都按截图衣物展示，只用衣橱补缺的类别
     */
    private fun pickTryOnCompanions(
        selectedItems: List<ScreenshotItem>,
        wardrobePool: List<ClothingItem>
    ): List<ClothingItem> {
        val wardrobe = wardrobePool.filter { it.id > 0 && !it.excluded }
        val ref = wardrobe.ifEmpty { _wardrobe.value.filter { !it.excluded } }
        if (ref.isEmpty()) return emptyList()
        val shotCats = selectedItems.map { it.category }.toSet()
        val basePool = wardrobePool
        if (basePool.isEmpty()) return emptyList()
        val result = mutableListOf<ClothingItem>()

        fun pickByCat(category: String, take: Int = 2): List<ClothingItem> =
            ref.filter { it.category == category }.take(take)

        // 截图单品按类别逐个决定要补的衣橱单品
        for (s in selectedItems) {
            when (s.category) {
                "上装" -> {
                    // 马甲类（subtype 含「马甲」或「背心」）：要配一件内搭 + 下装 + 鞋，马甲在最外面
                    val isVest = s.subtype.contains("马甲") || s.subtype.contains("背心") || s.name.contains("马甲")
                    if (isVest) {
                        // 内搭：优先保暖内搭/长袖T/衬衫，避免和截图同类（马甲不算）
                        val inner = ref.filter {
                            it.category == "上装" && !it.subtype.contains("马甲") &&
                                (it.subtype.contains("内搭") || it.subtype.contains("T恤") || it.subtype.contains("衬衫") ||
                                    it.subtype.contains("卫衣") || it.subtype.contains("毛衣") || it.subtype.contains("针织"))
                        }.take(1)
                        result.addAll(inner)
                    }
                    // 上装（非马甲）：不配外套（毛衣要完整展示）
                    result.addAll(pickByCat("下装", 1))
                    result.addAll(pickByCat("鞋子", 1))
                }
                "外套" -> {
                    // 外套本身是最外层：可配内搭 + 下装 + 鞋
                    result.addAll(ref.filter { it.category == "上装" }.take(1))
                    result.addAll(pickByCat("下装", 1))
                    result.addAll(pickByCat("鞋子", 1))
                }
                "下装" -> {
                    result.addAll(ref.filter { it.category == "上装" }.take(1))
                    result.addAll(pickByCat("鞋子", 1))
                }
                "连衣裙" -> {
                    result.addAll(pickByCat("鞋子", 1))
                }
                "鞋子" -> {
                    result.addAll(ref.filter { it.category == "上装" }.take(1))
                    result.addAll(pickByCat("下装", 1))
                }
                else -> {}
            }
        }
        // 去重（同类只保留 1~2 件）
        val dedup = result.distinctBy { it.id }
        // 若什么都没选到（如截图只有配饰），退化为「不限制」，让模型保持底图穿搭
        return dedup
    }

    /**
     * 截图试穿时「从衣橱里挑最合适的搭配单品」：
     * 把截图虚拟单品（id<0）当锚点交给搭配引擎，让引擎按「颜色协调 / 厚薄温度 / 风格 / 鞋季节」打分，
     * 选出最适合的一整套（top/bottom/shoes/outer/inner/vest/acc），并**只取衣橱单品**（id>0）返回。
     *
     * 对截图是上装（毛衣/卫衣等）的情况，额外剔除外套/马甲（避免盖住截图上装），
     * 保证试穿图里看到的就是「截图这件 + 衣橱里配的下装/鞋」。
     */
    /**
     * 把截图识别出的单品（完整信息：类别/细分/颜色/厚薄/保暖/季节/风格）转成虚拟 ClothingItem，
     * 让搭配引擎按「和衣橱一样的字段」给截图衣物打分、选配色/厚薄/鞋季节都匹配的衣橱单品。
     * （之前只带了 color+subtype，季节恒为四季、厚薄恒为适中、风格为空 → 搭配评分形同虚设）
     */
    private fun shotToVirtualItem(s: com.mohuan.app.ai.ScreenshotItem, i: Int): ClothingItem {
        val seasonStr = when {
            s.seasons.isEmpty() -> inferSeasonFromSubtype(s.subtype, s.category)
            s.seasons.size >= 4 || s.seasons.containsAll(listOf("春季", "夏季", "秋季", "冬季")) -> "四季通用"
            else -> s.seasons.joinToString(",")
        }
        // 虚拟衣物 id 必须「按截图衣物内容」生成（不能只用第几个单品 i）：
        // 之前 id = -(1000 + i) → 单件截图恒为 -1000 → 所有上衣在评分里长得一样，
        // 同颜色的不同上衣得到相同的排序 → 永远配同一条裤子、同一双鞋（用户反馈的问题）。
        val fp = listOf(
            s.name, s.category, s.subtype, s.color, s.thickness,
            s.styleTags.joinToString(","), s.seasons.joinToString(",")
        ).joinToString("|")
        val fpHash = fp.hashCode() and 0xFFFFFF
        return ClothingItem(
            id = -(1000L + fpHash),
            photoPath = "",
            category = s.category.ifBlank { "上装" },
            season = seasonStr,
            subtype = s.subtype,
            color = s.color,
            thickness = s.thickness.ifBlank { "适中" },
            isWarm = s.isWarm,
            styleTags = s.styleTags.joinToString(","),
            note = "来自截图",
            aiRecognized = false
        )
    }

    /** 截图衣物的「特征指纹」（用于让不同上衣选到不同裤/鞋，且同一张图结果稳定） */
    private fun shotFingerprint(selectedItems: List<ScreenshotItem>): String =
        selectedItems.joinToString("||") {
            listOf(it.name, it.category, it.subtype, it.color, it.thickness, it.styleTags.joinToString(","), it.seasons.joinToString(",")).joinToString("|")
        }

    private fun shotTagList(s: String): List<String> =
        s.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }

    /** 两个风格串的共同标签个数 */
    private fun styleOverlap(a: String, b: String): Int {
        val la = shotTagList(a); val lb = shotTagList(b)
        return la.count { it in lb }
    }

    /** 容易撞色的颜色对（与 OutfitEngine.clashingPairs 同口径） */
    private val shotClashPairs = setOf(
        "红色|绿色", "绿色|红色", "黄色|紫色", "紫色|黄色",
        "橙色|蓝色", "蓝色|橙色", "红色|紫色", "紫色|红色"
    )
    private val shotAnalogPairs = setOf(
        "蓝色|牛仔蓝", "牛仔蓝|蓝色", "蓝色|灰色", "灰色|蓝色",
        "米色|卡其色", "卡其色|米色", "棕色|卡其色", "卡其色|棕色",
        "粉色|红色", "红色|粉色", "黄色|橙色", "橙色|黄色",
        "绿色|牛仔蓝", "牛仔蓝|绿色", "棕色|米色", "米色|棕色"
    )
    private val shotNeutralColors = setOf("黑色", "白色", "灰色", "米色", "卡其色")

    /** 一套「截图衣物 + 衣橱下装 + 鞋」的匹配分：风格协调 + 配色 + 对比/呼应；撞色直接淘汰(-999) */
    private fun shotComboScore(top: ScreenshotItem, b: ClothingItem, s: ClothingItem): Int {
        val tc = top.color; val bc = b.color; val sc = s.color
        fun clash(x: String, y: String) = (x.isNotBlank() && y.isNotBlank() && "$x|$y" in shotClashPairs)
        if (clash(tc, bc) || clash(tc, sc) || clash(bc, sc)) return -999
        var v = 0
        v += styleOverlap(b.styleTags, top.styleTags.joinToString(",")) * 2
        v += styleOverlap(s.styleTags, top.styleTags.joinToString(",")) * 2
        v += styleOverlap(s.styleTags, b.styleTags)
        // 与上衣颜色有对比 → 加分（同色 → 略扣，避免一身同色）
        if (tc.isNotBlank() && bc.isNotBlank()) v += if (bc != tc) 1 else -1
        if (tc.isNotBlank() && sc.isNotBlank()) v += if (sc != tc) 1 else -1
        // 邻近色呼应
        if ("$tc|$bc" in shotAnalogPairs) v += 2
        if ("$tc|$sc" in shotAnalogPairs) v += 2
        if ("$bc|$sc" in shotAnalogPairs) v += 1
        // 中性色小加分（不压过风格/配色）
        if (bc in shotNeutralColors || tc in shotNeutralColors) v += 1
        if (sc in shotNeutralColors || tc in shotNeutralColors) v += 1
        return v
    }

    /**
     * 截图搭配的「裤 × 鞋」组合挑选（确定性、但不同上衣会落到不同组合）：
     *  1) 把衣橱里所有 下装 × 鞋 的组合打分（撞色淘汰），取「与最高分差 ≤3」的前段候选；
     *  2) 用截图衣物的「特征指纹」做稳定 hash 从候选里选一套 → 同色的不同上衣（名字/款式/风格不同）也会选到不同搭配；
     *  3) 同一张截图每次算出来都一样（不会随机跳变）。
     */
    private fun pickShotCompanions(
        selectedItems: List<ScreenshotItem>,
        w: WeatherInfo,
        wardrobe: List<ClothingItem>
    ): List<ClothingItem> {
        val top = selectedItems.firstOrNull { it.category == "上装" || it.category == "外套" } ?: selectedItems.firstOrNull() ?: return emptyList()
        val bottoms = wardrobe.filter { it.category == "下装" && !it.excluded }
        val shoesAll = wardrobe.filter { it.category == "鞋子" && !it.excluded }
        val shoes = shoesAll.filter {
            outfitEngine.shoeSeasonOk(it, w.temperature, outfitEngine.inferSeasonFromWeather(w))
        }.ifEmpty { shoesAll }
        if (bottoms.isEmpty() && shoes.isEmpty()) return emptyList()
        // 指纹里带上「款式名 + 颜色 + 风格 + 季节 + 厚度 + 图案关键词」，并用盐值打散高位，
        // 避免不同上衣的指纹只差几个字、取模后总撞到同一个候选。
        val rawFp = shotFingerprint(selectedItems) + "|" + top.color + "|" + top.styleTags.joinToString(",")
        var fpHash = rawFp.hashCode() and 0x7FFFFFFF
        fpHash = fpHash xor (fpHash ushr 13)
        fpHash = (fpHash * 0x5bd1e995) ushr 0
        fpHash = fpHash xor (fpHash ushr 15)
        // 关键：上面的乘法会让 int 溢出成负数，Kotlin 的 % 结果带符号 → shoes[负数] 直接 IndexOutOfBounds
        // （用户报错：Index -53 out of bounds for length 71）。取模前必须再次保证非负。
        fpHash = fpHash and 0x7FFFFFFF

        if (bottoms.isEmpty()) return listOf(shoes[fpHash % shoes.size])
        if (shoes.isEmpty()) return listOf(bottoms[fpHash % bottoms.size])

        data class Combo(val score: Int, val b: ClothingItem, val s: ClothingItem)
        val combos = mutableListOf<Combo>()
        for (b in bottoms) for (s in shoes) {
            combos.add(Combo(shotComboScore(top, b, s), b, s))
        }
        val best = combos.maxOf { it.score }
        // 可取候选：比最高分低不超过 3 分（仍在「合适」范围）且不是撞色
        val good = combos.filter { it.score >= best - 3 && it.score > -999 }
        val pick = if (good.isEmpty()) combos.maxByOrNull { it.score }!!
        else good[fpHash % good.size]
        return listOf(pick.b, pick.s)
    }

    /** 识别没给季节时，按细分类型推断一个季节（毛衣/卫衣→秋冬，T恤/短裤→夏，牛仔/西裤→四季） */
    private fun inferSeasonFromSubtype(subtype: String, category: String): String {
        val t = subtype
        return when {
            t.contains("羽绒") || t.contains("棉服") || t.contains("呢大衣") || t.contains("毛衣") || t.contains("加厚") -> "秋季,冬季"
            t.contains("T恤") || t.contains("短裤") || t.contains("裙子") && !t.contains("连衣裙") || t.contains("凉鞋") -> "夏季"
            t.contains("衬衫") || t.contains("长袖") || t.contains("卫衣") || t.contains("夹克") || t.contains("针织") -> "春季,秋季"
            t.contains("牛仔裤") || t.contains("西裤") || t.contains("休闲裤") -> "春季,秋季,冬季"
            category == "鞋子" -> "春季,秋季"
            else -> "四季通用"
        }
    }

    /**
     * 给「截图衣物 + 衣橱单品」的一套搭配打综合分：
     * 引擎分（配色/温度/厚薄/风格）+ 与截图衣物的配色对比/同色扣分 + 截图风格重合加分 + 稳定 tie-break。
     */
    private fun shotMatchScore(o: Outfit, anchors: List<ClothingItem>): Int {
        var sc = o.score
        val anchorColors = anchors.map { it.color }.filter { it.isNotBlank() }
        val primary = anchorColors.firstOrNull() ?: ""
        val bottom = o.bottom
        val shoes = o.shoes
        if (bottom != null && primary.isNotBlank() && bottom.color.isNotBlank()) {
            sc += if (bottom.color != primary) 3 else -3
            if (anchors.any { it.color == bottom.color }) sc -= 2
        }
        if (shoes != null && primary.isNotBlank() && shoes.color.isNotBlank()) {
            sc += if (shoes.color != primary) 3 else -3
            if (anchors.any { it.color == shoes.color }) sc -= 2
        }
        val anchorStyles = anchors.flatMap { it.styleTags.split(",").map { x -> x.trim() }.filter { x -> x.isNotBlank() } }
        if (anchorStyles.isNotEmpty()) {
            val allStyles = o.items.filter { it.id > 0 }.flatMap { it.styleTags.split(",").map { x -> x.trim() }.filter { x -> x.isNotBlank() } }
            sc += allStyles.count { it in anchorStyles } * 2
        }
        val key = "$primary|${bottom?.id}|${shoes?.id}|${o.top?.id}|${o.outerwear?.id}"
        var h = key.hashCode()
        h = h xor (h shr 16)
        sc += (h and 0x7FFFFFFF) % 5
        return sc
    }

    private fun chooseBestCompanions(
        selectedItems: List<ScreenshotItem>,
        manualWardrobe: List<ClothingItem>,
        w: WeatherInfo,
        wardrobe: List<ClothingItem>
    ): List<ClothingItem> {
        // 手动指定优先（用户自己选的衣橱衣物）
        if (manualWardrobe.isNotEmpty()) return manualWardrobe.filter { it.id > 0 }
        if (wardrobe.isEmpty()) return emptyList()

        // 【截图试穿专用】截图是「上装」时：从衣橱的（下装 × 鞋）组合池里挑最合适的一套。
        // 实测问题（2027-01-01）：旧逻辑里同颜色（尤其白色/花色/多色）的不同上衣会得到完全相同的排序 →
        // 永远配同一条裤子、同一双鞋。新逻辑按「风格匹配 + 配色 + 对比」，再用截图衣物指纹从「与最高分差≤3」的候选里选一套，
        // 同色的不同上衣（款式/风格/名称不同）也会落到不同组合，同一张图结果稳定。
        val shotTop = selectedItems.firstOrNull { it.category == "上装" || it.category == "外套" }
        if (shotTop != null) {
            val picked = pickShotCompanions(selectedItems, w, wardrobe)
            if (picked.isNotEmpty()) return picked
        }

        // 把截图单品转成虚拟 ClothingItem（id 负数），作为「已有的一件」参与搭配
        val shotVirtual = selectedItems.mapIndexed { i, s -> shotToVirtualItem(s, i) }
        // 截图里已经有的类别不再重复从衣橱补
        val shotCats = selectedItems.map { it.category }.toSet()
        // 截图是上装（非马甲）：不配外套/马甲，避免盖住截图上装
        val shotIsTop = selectedItems.any {
            it.category == "上装" && !(it.subtype.contains("马甲") || it.subtype.contains("背心") || it.name.contains("马甲"))
        }

        // 以「截图衣物」为锚点，让引擎按配色/温度/厚薄/风格给每一条衣橱裤子打分、配对鞋，
        // 然后从引擎给出的多套里按「与截图衣物的综合匹配度」(shotMatchScore) 挑最优的一套。
        // 实测（2026-12-31）：之前只按 tempFit 排序 → 不管截图是什么上衣都选同一条裤子/同一双鞋；
        // 现在改按「配色协调 + 对比 + 风格 + 厚薄」综合选，换一件上衣就换一套搭配。
        val anchors = shotVirtual.filter { it.category != "配饰" }
        val allOutfits = mutableListOf<Outfit>()
        for (anchor in anchors) {
            val outs = runCatching {
                outfitEngine.recommendForItem(anchor, wardrobe, w, shuffle = false).outfits
            }.getOrDefault(emptyList())
            allOutfits.addAll(outs)
        }
        // 截图是上装时去掉带外套/马甲的套（保证截图这件完整展示）
        val candidates = if (shotIsTop) {
            allOutfits.filter { o -> o.outerwear == null && o.vest == null }
        } else allOutfits
        // 只保留「真的搭配到衣橱单品」的套
        val withWardrobe = candidates.filter { o -> o.items.any { it.id > 0 } }
        // 按综合匹配度排序（同分按颜色/风格稳定打散，避免总是同一套）
        val ranked = withWardrobe.sortedByDescending { o -> shotMatchScore(o, anchors) }
        val picked = mutableListOf<ClothingItem>()
        ranked.firstOrNull()?.items?.filter { it.id > 0 }?.let { picked += it }

        // 兜底：若某类（下装/鞋）没被搭配引擎选中（如衣橱里该类只有一件且与截图同色/季节全不匹配），
        // 按「与截图衣物的配色协调 + 中性色 + 对比」挑一件衣橱单品，保证「下装 + 鞋」一定来自衣橱。
        val anchorColor = selectedItems.firstOrNull()?.color ?: ""
        fun fallbackScore(item: ClothingItem): Int {
            val c = item.color
            var sc = 0
            if (c.isNotBlank() && anchorColor.isNotBlank() && c != anchorColor) sc += 1
            if (c in setOf("黑色", "白色", "灰色", "米色", "卡其色", "牛仔蓝")) sc += 2
            return sc
        }
        for (cat in listOf("下装", "鞋子")) {
            if (cat in shotCats) continue
            if (picked.none { it.category == cat }) {
                val cands = wardrobe.filter { it.category == cat && !it.excluded }
                val seasonal = if (cat == "鞋子") {
                    cands.filter { outfitEngine.shoeSeasonOk(it, w.temperature, outfitEngine.inferSeasonFromWeather(w)) }.ifEmpty { cands }
                } else cands
                val best = seasonal.maxByOrNull { fallbackScore(it) }
                if (best != null) picked += best
            }
        }
        val bestSet = picked.distinctBy { it.id }.take(4)
        return if (shotIsTop) {
            bestSet.filterNot { it.category == "外套" || com.mohuan.app.recommend.Layering.isVest(it) }
        } else bestSet
    }

    /**
     * 截图试穿的「衣橱自动补位」：
     * 截图里已有的类别（如上装/鞋子）不再重复补，缺失的类别（下装/外套/鞋子等）从衣橱里按当前天气挑最合适的；
     * 同时返回围绕「截图衣物 + 衣橱搭配」的几套推荐搭配（使用 outfitEngine 的规则打分）。
     *
     * 返回：补位单品（最合适的一套）+ 推荐搭配列表（含截图虚拟单品 + 衣橱单品的组合）。
     */
    private suspend fun autoMatchWardrobeForScreenshot(
        selectedItems: List<ScreenshotItem>,
        manualWardrobe: List<ClothingItem>
    ): ScreenshotAutoMatch {
        val w = _weather.value ?: WeatherInfo(
            cityName = "未知", weatherDesc = "—",
            temperature = 18.0, feelsLike = 18.0,
            tempMin = 15.0, tempMax = 22.0, humidity = 50,
            precipProbability = 0, weatherCode = 0
        )
        val wardrobe = _wardrobe.value.filter { !it.excluded }
        if (wardrobe.isEmpty()) return ScreenshotAutoMatch(emptyList(), emptyList())

        // 截图里已包含的类别（避免重复补：截图有上装就不再补上装）
        val shotCats = selectedItems.map { it.category }.toSet()

        // 把截图单品转成「虚拟 ClothingItem」，方便塞进 Outfit 展示（id 用负数避免与真实 id 冲突）
        val shotItems = selectedItems.mapIndexed { i, s -> shotToVirtualItem(s, i) }
        fun isShot(it: ClothingItem) = it.id < 0

        // 【截图是上装 + 没手动指定】第一套推荐 = pickShotCompanions 的结果（与真正试穿用的一致）
        val shotTop = selectedItems.firstOrNull { it.category == "上装" || it.category == "外套" }
        if (shotTop != null && manualWardrobe.isEmpty()) {
            val picked = pickShotCompanions(selectedItems, w, wardrobe)
            if (picked.isNotEmpty()) {
                val anchor = shotItems.firstOrNull { it.category == "上装" || it.category == "外套" } ?: shotItems.first()
                val bottom = picked.firstOrNull { it.category == "下装" }
                val shoes = picked.firstOrNull { it.category == "鞋子" }
                val first = Outfit(
                    name = "截图款搭配",
                    top = if (anchor.category == "外套") null else anchor,
                    outerwear = if (anchor.category == "外套") anchor else null,
                    bottom = bottom, dress = null, shoes = shoes, accessory = null,
                    reason = "按截图款的颜色和风格从衣橱里挑的最合适搭配",
                    tags = buildList { add(anchor.color); bottom?.let { add(it.color) }; shoes?.let { add(it.color) } },
                    inner = null,
                    score = 100,
                    vest = null
                )
                // 其余 2 套仍按旧逻辑产出（从下面的推荐里取，去掉第一套重复）
                val rest = runCatching {
                    val outs = mutableListOf<Outfit>()
                    for (a in shotItems.filter { it.category != "配饰" }) {
                        val m = outfitEngine.recommendForItem(a, wardrobe, w, shuffle = false).outfits
                        outs.addAll(m)
                    }
                    outs
                        .filter { o -> o.outerwear == null && o.vest == null && o.items.any { !isShot(it) } }
                        .distinctBy { o -> o.items.filter { !isShot(it) }.map { it.id }.sorted() }
                        .sortedByDescending { o -> shotMatchScore(o, shotItems) }
                        .take(2)
                }.getOrDefault(emptyList())
                val finalOutfits = (listOf(first) + rest).take(3)
                val autoWardrobe = picked
                return ScreenshotAutoMatch(finalOutfits, autoWardrobe)
            }
        }

        // 围绕截图衣物做「补位」：先把截图单品当锚点，用规则引擎配上衣橱里缺的类别
        val anchors = shotItems.filter { it.category != "配饰" }
        val shotIsTop = selectedItems.any {
            it.category == "上装" && !(it.subtype.contains("马甲") || it.subtype.contains("背心") || it.name.contains("马甲"))
        }
        // 1) 用 recommendForItem(截图锚点) 补下装+鞋（+外套）
        val anchorOutfits = mutableListOf<Outfit>()
        for (anchor in anchors) {
            val match = when (anchor.category) {
                "上装", "外套", "下装", "鞋子", "连衣裙" -> outfitEngine.recommendForItem(anchor, wardrobe, w, shuffle = false).outfits
                else -> emptyList()
            }
            val withWardrobe = match.filter { o -> o.items.any { !isShot(it) } }
            anchorOutfits.addAll(withWardrobe)
        }
        // 2) 截图是上装时：引擎会配外套叠穿 → 试穿时不能盖住截图这件，所以推荐只保留「无外套/无马甲」的
        val baseOutfits = if (shotIsTop) {
            anchorOutfits.filter { o -> o.outerwear == null && o.vest == null }
        } else anchorOutfits
        // 3) 按「与截图衣物的综合匹配度」排序（配色对比/风格/厚薄），取前 3 套
        val ranked = baseOutfits
            .distinctBy { o -> o.items.map { it.id }.sorted() }
            .sortedByDescending { o -> shotMatchScore(o, anchors) }
            .take(3)
        // 兜底：若真的没推荐出（衣橱没有该类单品/季节全不匹配），再用当日推荐补
        val finalOutfits = if (ranked.isNotEmpty()) ranked.toList()
            else outfitEngine.recommendToday(wardrobe, w, shuffle = false).outfits
                .map { o -> mergeShotItemsIntoOutfit(o, shotItems) }.take(3)

        // 补位单品：取最优搭配里的衣橱单品（去掉截图虚拟单品）
        val best = finalOutfits.firstOrNull()
        val autoWardrobe = best?.items?.filter { !isShot(it) }?.take(4) ?: emptyList()
        // 补位单品与「试穿时实际用到的搭配」保持一致：二者取同一套最优搭配
        return ScreenshotAutoMatch(finalOutfits, autoWardrobe)
    }

    /** 把截图虚拟单品（id<0）替换掉搭配里同角色的槽位，形成「截图款 + 衣橱款」的完整一套 */
    private fun mergeShotItemsIntoOutfit(o: Outfit, shotItems: List<ClothingItem>): Outfit {
        val shotByCat = shotItems.associateBy { it.category }
        val top = shotByCat["上装"] ?: o.top
        val outer = shotByCat["外套"] ?: o.outerwear
        val bottom = shotByCat["下装"] ?: o.bottom
        val dress = shotByCat["连衣裙"] ?: o.dress
        val shoes = shotByCat["鞋子"] ?: o.shoes
        val acc = shotByCat["配饰"] ?: o.accessory
        return o.copy(
            top = top, outerwear = outer, bottom = bottom, dress = dress, shoes = shoes, accessory = acc,
            name = if (shotItems.isNotEmpty()) "截图款搭配" else o.name,
            reason = "用衣橱单品的配色/厚薄围绕截图款搭配"
        )
    }

    /**
     * 用视觉模型把这次要试穿的截图衣物「精确描述」出来（主色+辅色/拼接色+花型+领型+袖口+下摆+材质），
     * 写进试穿指令里让生图模型 1:1 复刻（之前只给一块裁剪图，花纹和配色容易走样）。
     * 失败返回 null（不影响试穿主流程）。
     */
    private suspend fun describeScreenshotItemPrecisely(
        screenshotPath: String,
        selectedItems: List<ScreenshotItem>
    ): String? {
        val b64 = ImageBase64.encode(screenshotPath, maxDim = 1280, quality = 90) ?: return null
        val names = selectedItems.joinToString("、") { it.name }
        // 实测（2026-12-31）：hy4-flash 是推理模型，长 prompt 会让它把 max_tokens 全用在 reasoning 上、
        // 最终 content 为空 → 试穿 prompt 里拿不到「深棕罗纹」这类关键描述（33 原图 → 44 生成图罗纹变浅、图案走样）。
        // 改成短 prompt（约 50 字，输出 80~120 字描述），实测 20 张上衣图全部稳定返回、2~4 秒。
        val sys = "只输出衣服描述，不解释。"
        val user = "描述这件衣服（$names）：主色、对比色拼接部位(领口/袖口/下摆/袖子等)、图案或文字logo、领型、材质、版型。120字内。"
        return try {
            com.mohuan.app.ai.HunyuanClient().chatWithImage(sys, userText = user, imageBase64 = b64)
                ?.takeIf { it.length >= 12 }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- 截图裁剪的颜色判断辅助 ----------

    /** 把颜色名映射到 RGB 参考值（没有匹配返回 null） */
    private fun colorNameToRgb(name: String): IntArray? {
        val n = name.trim()
        if (n.isBlank() || n == "未识别") return null
        val rules = listOf(
            listOf("黑") to intArrayOf(28, 28, 30),
            listOf("白") to intArrayOf(238, 236, 230),
            listOf("灰") to intArrayOf(140, 140, 142),
            listOf("红") to intArrayOf(170, 50, 45),
            listOf("粉") to intArrayOf(226, 170, 175),
            listOf("橙", "橘") to intArrayOf(214, 138, 70),
            listOf("黄") to intArrayOf(222, 190, 90),
            listOf("绿") to intArrayOf(90, 140, 90),
            listOf("蓝") to intArrayOf(70, 110, 160),
            listOf("紫") to intArrayOf(140, 110, 165),
            listOf("棕", "咖", "驼", "杏", "卡其", "米", "燕麦") to intArrayOf(160, 130, 100)
        )
        rules.forEach { (kws, rgb) ->
            if (kws.any { n.contains(it) }) return rgb
        }
        return null
    }

    /**
     * 猜测裁剪框内「这件衣服」的代表色：
     * - 优先用识别出的颜色名对应的 RGB；
     * - 否则取裁剪框中心 40% 区域的平均色（主体一定是衣服）。
     */
    private fun referenceColorGuess(bmp: android.graphics.Bitmap, l: Int, t: Int, w: Int, h: Int, colorName: String): IntArray? {
        colorNameToRgb(colorName)?.let { return it }
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var n = 0
        val x0 = l + w * 3 / 10; val x1 = l + w * 7 / 10
        val y0 = t + h * 3 / 10; val y1 = t + h * 7 / 10
        val stepX = ((x1 - x0) / 12).coerceAtLeast(1)
        val stepY = ((y1 - y0) / 12).coerceAtLeast(1)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))
                sr += android.graphics.Color.red(p); sg += android.graphics.Color.green(p); sb += android.graphics.Color.blue(p); n++
                x += stepX
            }
            y += stepY
        }
        if (n < 4) return null
        return intArrayOf((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt())
    }

    /** 一行里「大部分像素颜色和参考色差别很大」→ 认为这行是别的衣物（裤子/鞋/背景） */
    private fun rowDiffersFrom(bmp: android.graphics.Bitmap, l: Int, row: Int, w: Int, ref: IntArray): Boolean {
        var diff = 0; var n = 0
        val step = (w / 20).coerceAtLeast(1)
        var x = l
        while (x < l + w && x < bmp.width) {
            val p = bmp.getPixel(x, row.coerceIn(0, bmp.height - 1))
            val d = kotlin.math.abs(android.graphics.Color.red(p) - ref[0]) +
                kotlin.math.abs(android.graphics.Color.green(p) - ref[1]) +
                kotlin.math.abs(android.graphics.Color.blue(p) - ref[2])
            if (d > 90) diff++
            n++
            x += step
        }
        return n > 0 && diff * 2 > n
    }

    /** 一列里「大部分像素颜色和参考色差别很大」→ 认为这列是别的衣物 */
    private fun colDiffersFrom(bmp: android.graphics.Bitmap, col: Int, t: Int, h: Int, ref: IntArray): Boolean {
        var diff = 0; var n = 0
        val step = (h / 16).coerceAtLeast(1)
        var y = t
        while (y < t + h && y < bmp.height) {
            val p = bmp.getPixel(col.coerceIn(0, bmp.width - 1), y)
            val d = kotlin.math.abs(android.graphics.Color.red(p) - ref[0]) +
                kotlin.math.abs(android.graphics.Color.green(p) - ref[1]) +
                kotlin.math.abs(android.graphics.Color.blue(p) - ref[2])
            if (d > 90) diff++
            n++
            y += step
        }
        return n > 0 && diff * 2 > n
    }

    /**
     * 用视觉模型读出「模特底图里模特现在穿的是什么」（如「黑色毛衣、灰色运动裤、白色运动鞋」）。
     * 用于在试穿指令里明确点出「这些旧衣服要被替换」——否则 hy-image-v3.5 会保留底图的裤子和鞋。
     * 失败返回空串（不影响流程）。
     */
    private suspend fun describeModelBaseOutfit(modelPath: String): String {
        val b64 = ImageBase64.encode(modelPath, maxDim = 1024, quality = 84) ?: return ""
        // 短 prompt（同 describeScreenshotItemPrecisely 的原因：长 prompt 会让 hy4-flash 把 token 全用在推理上、返回空）
        val sys = "用一句话描述照片中人物穿的衣服（上衣、裤子、鞋）。不解释。"
        val user = "这个人身上穿的上衣、裤子、鞋分别是什么颜色和款式？"
        val reply = runCatching { HunyuanClient().chatWithImage(sys, userText = user, imageBase64 = b64) }.getOrNull() ?: return ""
        return reply.replace("\n", " ").trim().take(120)
    }

    /**
     * 供界面展示：根据当前选中的截图单品，实时算出「自动搭配的衣橱单品」（下装/鞋子/外套等）。
     * 与真正生成时用的是同一套逻辑（chooseBestCompanions），所以界面上看到的 = 实际会配的，用户可以照着换。
     */
    fun autoCompanionsForScreenshot(selected: List<com.mohuan.app.ai.ScreenshotItem>): List<ClothingItem> {
        if (selected.isEmpty()) return emptyList()
        return runCatching {
            chooseBestCompanions(
                selectedItems = selected,
                manualWardrobe = emptyList(),
                w = _weather.value ?: WeatherInfo(
                    cityName = "未知", weatherDesc = "—",
                    temperature = 18.0, feelsLike = 18.0,
                    tempMin = 15.0, tempMax = 22.0, humidity = 50,
                    precipProbability = 0, weatherCode = 0
                ),
                wardrobe = _wardrobe.value.filter { !it.excluded }
            )
        }.getOrDefault(emptyList())
    }

    /** 把截图里的某个单品（坐标 0~1000）裁剪成独立图片，存到 filesDir/crops，失败返回 null */
    private suspend fun cropFromScreenshot(screenshotPath: String, item: ScreenshotItem): String? =
        withContext(Dispatchers.IO) {
            try {
                val bmp = android.graphics.BitmapFactory.decodeFile(screenshotPath) ?: return@withContext null
                val w = bmp.width
                val h = bmp.height
                val left = (item.left * w / 1000f).toInt().coerceIn(0, w - 1)
                val top = (item.top * h / 1000f).toInt().coerceIn(0, h - 1)
                val right = (item.right * w / 1000f).toInt().coerceIn(left + 1, w)
                val bottom = (item.bottom * h / 1000f).toInt().coerceIn(top + 1, h)
                val cropW = (right - left).coerceAtLeast(1)
                val cropH = (bottom - top).coerceAtLeast(1)
                // 上装/下装这类「穿在模特身上、周围可能有其它衣物」的类别：
                // 识别框可能把旁边/下面的裤子、鞋也框进来 → 用「颜色」判断：
                // 从框的底部（以及两侧）把那些「明显不是这件衣服颜色」的像素切掉（如灰裤子、白鞋），
                // 同时再收一点边缘，保证参考图里只有截图这件上衣本身（用户反馈：换不同上衣试穿，配的总是截图里那条裤子和鞋）。
                val shrink = item.category == "上装" || item.category == "下装"
                var useL = left
                var useT = top
                var useW = cropW
                var useH = cropH
                if (shrink) {
                    // 1) 先收掉侧边/上下一点边缘（保留中间主体）
                    val sx = (cropW * 0.06f).toInt()
                    val sy = (cropH * 0.04f).toInt()
                    useL = (left + sx).coerceIn(0, w - 1)
                    useT = (top + sy).coerceIn(0, h - 1)
                    useW = (cropW - sx * 2).coerceAtLeast(1).coerceAtMost(w - useL)
                    useH = (cropH - sy * 2).coerceAtLeast(1).coerceAtMost(h - useT)
                    // 2) 按颜色切掉底部/两侧不属于这件衣服的区域（裤子/鞋色差明显）
                    val ref = referenceColorGuess(bmp, useL, useT, useW, useH, item.color)
                    if (ref != null) {
                        // 从底部往上扫：连续多行「大部分像素颜色和参考色差很大」就认为切到了别的衣物，从那里截断
                        var row = useT + useH - 1
                        var cutRows = 0
                        while (row > useT + (useH * 0.35f).toInt()) {
                            if (rowDiffersFrom(bmp, useL, row, useW, ref)) {
                                cutRows++
                            } else {
                                // 连续 3 行都是同色 → 停
                                if (cutRows > 0) break
                            }
                            if (cutRows >= 2) break
                            row--
                        }
                        if (cutRows >= 2) {
                            val newH = (row - useT).coerceAtLeast((useH * 0.45f).toInt())
                            useH = newH.coerceAtMost(useH)
                        }
                        // 再从左右两侧向内收掉明显不是这件衣服颜色的列（例如上衣旁边的裤子）
                        var l = useL
                        var r = useL + useW - 1
                        var lCut = 0
                        while (l < useL + (useW * 0.25f).toInt() && colDiffersFrom(bmp, l, useT, useH, ref)) { l++; lCut++ }
                        var rCut = 0
                        while (r > useL + useW - (useW * 0.25f).toInt() && colDiffersFrom(bmp, r, useT, useH, ref)) { r--; rCut++ }
                        if (lCut >= 3 || rCut >= 3) {
                            useL = l.coerceIn(0, w - 1)
                            useW = (r - l + 1).coerceAtLeast(1).coerceAtMost(w - useL)
                        }
                    }
                }
                val crop = android.graphics.Bitmap.createBitmap(bmp, useL, useT, useW, useH)
                val outDir = java.io.File(getApplication<Application>().filesDir, "crops")
                outDir.mkdirs()
                val outFile = java.io.File(outDir, "crop_${System.currentTimeMillis()}_${item.left}.jpg")
                java.io.FileOutputStream(outFile).use { fos ->
                    crop.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, fos)
                }
                outFile.absolutePath
            } catch (e: Exception) {
                null
            }
        }

    /** 截图单品裁剪图用于「计划购买清单」的图片展示 */
    suspend fun saveScreenshotCropForWish(screenshotPath: String, item: ScreenshotItem): String? =
        cropFromScreenshot(screenshotPath, item)

    /** 衣橱衣物在试穿指令里的角色描述（截图试穿用） */
    private fun describeWardrobeItemForTryOn(item: ClothingItem): String {
        val isVest = com.mohuan.app.recommend.Layering.isVest(item)
        val role = when {
            isVest -> "中间层马甲"
            item.category == "上装" -> "上装"
            item.category == "下装" -> "下装"
            item.category == "外套" -> "外套（最外层）"
            item.category == "连衣裙" -> "连衣裙"
            item.category == "鞋子" -> "鞋子"
            item.category == "配饰" -> "配饰"
            else -> "衣物"
        }
        val type = if (item.subtype.isNotBlank() && item.subtype != "未细分") item.subtype else item.category
        val color = if (item.color.isNotBlank() && item.color != "未识别") item.color else ""
        return "$role-${color}${type}（来自衣橱）"
    }

    /** 同步调用版裁剪（内部直接在主线程做 IO 不安全，但加 btn 都是小图；实际在协程里调） */
    fun cropNow(screenshotPath: String, item: ScreenshotItem?): String? {
        if (item == null || screenshotPath.isBlank()) return null
        return runCatching { cropFromScreenshotBlocking(screenshotPath, item) }.getOrNull()
    }

    private fun cropFromScreenshotBlocking(screenshotPath: String, item: ScreenshotItem): String? {
        val bmp = android.graphics.BitmapFactory.decodeFile(screenshotPath) ?: return null
        val w = bmp.width
        val h = bmp.height
        val left = (item.left * w / 1000f).toInt().coerceIn(0, w - 1)
        val top = (item.top * h / 1000f).toInt().coerceIn(0, h - 1)
        val right = (item.right * w / 1000f).toInt().coerceIn(left + 1, w)
        val bottom = (item.bottom * h / 1000f).toInt().coerceIn(top + 1, h)
        val crop = android.graphics.Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
        val outDir = java.io.File(getApplication<Application>().filesDir, "crops")
        outDir.mkdirs()
        val outFile = java.io.File(outDir, "crop_${System.currentTimeMillis()}_${item.left}.jpg")
        java.io.FileOutputStream(outFile).use { fos ->
            crop.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, fos)
        }
        return outFile.absolutePath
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
                // 登录成功：云端有模特底图时自动恢复到本地（换手机/重装不用重新上传）
                restoreModelPhotoFromCloud()
                // 登录成功：从云端恢复「穿着记录 / 计划购买清单 / 出行计划 / 形象诊断 / 价格」
                // （重装/换手机后登录账号即可找回，之前只在启动校验里调用、登录后没调，导致清单和诊断丢失）
                restoreUserDataFromCloud()
                // 合并当日已用试穿次数（防卸载重装后重置）
                mergeTryOnQuotaFromCloud()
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
        // 若用户有「生效中的出行计划」（日期内 + 定位到计划城市）：主页推荐只使用计划携带的衣物
        val planWardrobe = activePlanWardrobe()
        val usingPlan = _activeTravelPlan.value != null
        // 1. 先用本地规则引擎同步生成推荐（秒开，不阻塞）
        val ruleResult = if (_isTodayRecommend.value) {
            outfitEngine.recommendToday(planWardrobe, w, shuffle)
        } else {
            outfitEngine.recommend(planWardrobe, w, _currentSeason.value, shuffle)
        }
        val withPlanTip = if (usingPlan) {
            val ap = _activeTravelPlan.value!!
            ruleResult.copy(tips = listOf("✈️ 正在执行「${ap.city}」出行计划：只推荐计划携带的衣物（${ap.planItemIds.size - ap.avoidedIds.size} 件）") + ruleResult.tips)
        } else ruleResult
        // 形象诊断（色彩季型/脸型/体型）对结果做保守加分（未诊断 = 原样返回）
        val boosted = ProfileBoost.apply(withPlanTip, _diagnosis.value)
        _recommendation.value = boosted

        // 2. 后台调用混元 AI 增强：成功后替换为 AI 优化过的结果，失败保持规则结果
        //    注意：shuffle（刷新一批）时不走 AI 增强，避免 AI 校验把随机结果拉回固定排序
        //    目标季节：今日推荐模式传 null（按气温），否则传当前选定季节，让 AI 校验季节合理性
        if (!shuffle && ruleResult.outfits.isNotEmpty()) {
            val targetSeason = if (_isTodayRecommend.value) null else _currentSeason.value
            viewModelScope.launch {
                // 把个人形象诊断（季型/体型/脸型）一起交给 AI 重排，让它按「适合你的」来排序
                val profileText = _diagnosis.value.profileText()
                val enhanced = outfitAi.enhance(planWardrobe, w, ruleResult.outfits, targetSeason, profileText)
                if (enhanced.isNotEmpty() && enhanced != ruleResult.outfits) {
                    _recommendation.value = ProfileBoost.apply(withPlanTip.copy(outfits = enhanced), _diagnosis.value)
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
            _anchorRecommendation.value = ProfileBoost.apply(result, _diagnosis.value)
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
     *
     * 支持两类输入：
     *  - 动作/场景：「我要去上班」「去旅游」「周末逛街」→ 按场景/风格/习惯挑搭配
     *  - 目的地：「我要去三亚」「去海南」「去福州」→ 查该地实时气温，按当地天气挑搭配
     *
     * 流程：解析目的地/动作 → 取目的地天气（若有）→ 规则引擎拿候选
     *      → 本地立刻兜底出结果（AI 不可用时也能用）→ AI(视觉) 按场景精选替换。
     */
    fun searchByScenario(query: String) {
        val q = query.trim()
        _scenarioQuery.value = q
        if (q.isBlank()) {
            _scenarioRecommendation.value = null
            _scenarioLoading.value = false
            return
        }

        val localW = _weather.value ?: WeatherInfo(
            cityName = "未知", weatherDesc = "—",
            temperature = 18.0, feelsLike = 18.0,
            tempMin = 15.0, tempMax = 22.0, humidity = 50,
            precipProbability = 0, weatherCode = 0
        )
        val all = _wardrobe.value
        if (all.isEmpty()) {
            _scenarioRecommendation.value = OutfitRecommendation(
                outfits = emptyList(),
                tips = listOf("衣橱还是空的，先添加衣物再搜索。"),
                weatherSummary = ""
            )
            return
        }

        _scenarioLoading.value = true
        viewModelScope.launch {
            try {
                // 1. 解析目的地（如「我要去三亚」）→ 取目的地天气；解析动作/场景词
                val dest = parseDestination(q)
                var searchW = localW
                var destName = ""
                if (dest != null) {
                    val geo = runCatching { weatherService.searchCity(dest) }.getOrNull()?.firstOrNull()
                    if (geo != null) {
                        val pureName = geo.cityName.split(Regex("\\s+")).first()
                        weatherService.getWeatherByLocation(geo.latitude, geo.longitude, pureName)
                            .onSuccess { searchW = it; destName = pureName }
                    }
                }

                // 2. 规则引擎按「目的地天气（或本地天气）」拿候选
                //    今日推荐模式本来就不锁季节；指定季节时用目的地/本地推断的季节
                val baseSeason = if (destName.isNotBlank()) computeInferredSeason(searchW) else _currentSeason.value
                val base = if (_isTodayRecommend.value) {
                    outfitEngine.recommendToday(all, searchW).outfits
                } else {
                    outfitEngine.recommend(all, searchW, baseSeason).outfits
                }
                if (base.isEmpty()) {
                    _scenarioRecommendation.value = OutfitRecommendation(
                        outfits = emptyList(),
                        tips = listOf(
                            if (destName.isNotBlank()) "没有适合「$destName」（${searchW.temperature.toInt()}℃）的搭配，换个季节或添加衣物试试。"
                            else "当前没有可选的搭配，可先添加衣物或换个季节看看。"
                        ),
                        weatherSummary = ""
                    )
                    return@launch
                }

                // 3. 本地语义兜底：立即出结果（AI 不可用/慢时也能用）
                val localHits = localScenarioMatch(base, q, searchW, destName)
                val tipsLocal = buildScenarioTips(q, localHits.size, fromAi = false, dest = destName, w = searchW)
                _scenarioRecommendation.value = OutfitRecommendation(
                    outfits = localHits,
                    tips = tipsLocal,
                    weatherSummary = ""
                )
                _scenarioLoading.value = false // 本地结果已出，取消按钮 loading（AI 在后台继续）

                // 4. 后台调用 AI（视觉）按场景精选
                val aiQuery = if (destName.isNotBlank()) "$q（目的地：$destName，当地气温 ${searchW.temperature.toInt()}℃，天气 ${searchW.weatherDesc}）" else q
                val aiHits = outfitAi.filterByScenario(all, searchW, base, aiQuery, baseSeason.takeIf { !_isTodayRecommend.value && destName.isBlank() })
                if (aiHits.isNotEmpty()) {
                    _scenarioRecommendation.value = OutfitRecommendation(
                        outfits = aiHits,
                        tips = buildScenarioTips(q, aiHits.size, fromAi = true, dest = destName, w = searchW),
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
     * 从用户输入里解析「目的地城市名」：
     * 「我要去三亚」「去海南」「去福州玩」「周末飞三亚」等 → 提取地名；识别不到返回 null。
     */
    private fun parseDestination(query: String): String? {
        val q = query.trim()
        // 去掉常见动作/前缀词，取剩余部分作为候选地名
        val prefixes = listOf(
            "我要去", "我要到", "我要飞", "我想去", "我想去往", "想去", "想要去",
            "去往", "前往", "飞往", "出发去", "准备去", "打算去", "周末去", "假期去",
            "要去", "去", "到", "飞"
        )
        val suffixes = listOf("玩", "旅游", "旅行", "出差", "度假", "旅游玩", "逛逛", "看看", "一趟", "几天", "旅行玩", "工作", "上班")
        var cand = q
        for (p in prefixes) {
            if (cand.startsWith(p) && cand.length > p.length) { cand = cand.removePrefix(p); break }
        }
        for (s in suffixes) {
            if (cand.endsWith(s) && cand.length > s.length) { cand = cand.removeSuffix(s); break }
        }
        // 清理残留标点/空格
        cand = cand.trim().trim('，', ',', '。', '！', '!', '？', '?', '的', ' ')
        // 地名太短或太长都丢弃（如"上班"这类动作词不当地名）
        if (cand.length < 2 || cand.length > 8) return null
        // 常见非地名动作词排除
        val actionWords = setOf("上班", "下班", "旅游", "旅行", "逛街", "约会", "面试", "运动", "健身", "聚会", "派对", "吃饭", "看展", "拍照", "运动健身")
        if (cand in actionWords) return null
        return if (cand.isNotBlank()) cand else null
    }

    /**
     * 本地语义兜底：把用户输入拆成「动作词 + 风格/场景关键词」（内置同义词表），
     * 匹配搭配的 style/scenes/reason/name/tags；若都是「目的地型」输入则按天气温度直接给候选。
     */
    private fun localScenarioMatch(outfits: List<Outfit>, query: String, w: WeatherInfo, dest: String): List<Outfit> {
        val q = query.trim()
        val terms = mutableListOf<String>()

        // 同义词表：动作/场景 → 合适的风格关键词
        val synonyms = mapOf(
            "上班" to listOf("通勤", "上班", "职场", "商务", "办公", "简约", "干练"),
            "通勤" to listOf("通勤", "上班", "职场", "商务", "办公", "简约"),
            "出差" to listOf("商务", "通勤", "职场", "正装", "干练"),
            "约会" to listOf("约会", "浪漫", "优雅", "甜美", "休闲", "温柔"),
            "面试" to listOf("面试", "商务", "正装", "正式", "职场", "简约"),
            "运动" to listOf("运动", "健身", "跑步", "活力", "户外", "休闲"),
            "健身" to listOf("运动", "健身", "跑步", "活力", "休闲"),
            "逛街" to listOf("逛街", "购物", "休闲", "日常", "街头", "时尚"),
            "吃饭" to listOf("休闲", "日常", "简约", "甜美"),
            "聚会" to listOf("聚会", "朋友", "派对", "休闲", "时尚", "潮流"),
            "派对" to listOf("聚会", "派对", "街头", "潮流", "时尚"),
            "校园" to listOf("校园", "学院", "学生", "日常"),
            "上课" to listOf("校园", "学院", "学生", "日常", "休闲"),
            "婚礼" to listOf("婚礼", "正式", "优雅", "礼服"),
            "看展" to listOf("简约", "文艺", "时尚", "通勤"),
            "拍照" to listOf("时尚", "潮流", "街头", "甜美", "优雅"),
            "旅游" to listOf("旅行", "出游", "度假", "户外", "休闲", "轻便"),
            "旅行" to listOf("旅行", "出游", "度假", "户外", "休闲", "轻便"),
            "玩" to listOf("休闲", "日常", "时尚", "舒适"),
            "度假" to listOf("度假", "海边", "清凉", "休闲"),
            "海边" to listOf("海边", "海滩", "度假", "清凉"),
            "海滩" to listOf("海边", "海滩", "度假", "清凉"),
            "户外" to listOf("户外", "运动", "休闲", "旅行"),
            "散步" to listOf("休闲", "日常", "舒适", "简约"),
        )
        // 把 query 里出现的关键词展开成同义词，以及整句本身
        terms.add(q)
        synonyms.keys.forEach { k -> if (q.contains(k)) synonyms[k]?.let { terms.addAll(it) } }
        // 目的地型输入：如「我要去三亚」，除了地名去匹配，还要按「当地气温」挑：这里先不强过滤温度，
        // 而是在下面的 score 里用天气做加权（太厚/太薄的打分更低）。
        val isDestQuery = dest.isNotBlank()

        fun hayOf(o: Outfit): String = buildString {
            append(o.name).append(' ')
            append(o.reason).append(' ')
            append(o.style).append(' ')
            o.scenes.forEach { append(it).append(' ') }
            o.tags.forEach { append(it).append(' ') }
        }

        // 1) 关键词命中（动作词）
        val kwHits = outfits.filter { o ->
            val hay = hayOf(o)
            terms.any { t -> t.isNotBlank() && hay.contains(t, ignoreCase = true) }
        }

        // 2) 目的地型 / 关键词全无 → 按当地气温挑：从全部候选里按「厚度匹配天气」排序（不空手）
        if (kwHits.isNotEmpty() && !isDestQuery) return kwHits
        if (isDestQuery) {
            // 目的地：按当地气温对候选排序（薄≈热、厚≈冷），取前若干
            val sorted = outfits.sortedByDescending { o -> weatherFitScore(o, w) }
            return sorted.take(minOf(8, sorted.size))
        }
        // 关键词没命中：返回按天气排好序的一批（避免「搜不到」）
        val sorted = outfits.sortedByDescending { o -> weatherFitScore(o, w) }
        return sorted.take(minOf(6, sorted.size))
    }

    /** 搭配与当地天气的匹配度（温度→厚度）：越合适分越高 */
    private fun weatherFitScore(o: Outfit, w: WeatherInfo): Int {
        val t = w.temperature
        val items = o.items
        if (items.isEmpty()) return 0
        var score = 0
        // 是否有厚/保暖衣物
        val hasWarm = items.any { it.isWarm || it.thickness == "厚" || it.thickness == "加厚" }
        val hasLight = items.any { it.thickness == "薄" }
        when {
            t >= 28 -> { if (!hasWarm) score += 5; if (hasLight) score += 4 }
            t >= 22 -> { if (!hasWarm) score += 4 }
            t >= 12 -> { if (!hasWarm && !hasLight) score += 3; if (hasWarm) score += 1 }
            t >= 5 -> { if (hasWarm) score += 4 }
            else -> { if (hasWarm) score += 5; if (hasLight) score -= 2 }
        }
        // 雨天偏好防水
        if (w.condition.isRainy || w.condition.isSnowy) {
            if (items.any { it.isWaterproof }) score += 2
        }
        return score
    }

    private fun buildScenarioTips(query: String, count: Int, fromAi: Boolean, dest: String, w: WeatherInfo): List<String> {
        val destInfo = if (dest.isNotBlank()) "目的地「$dest」当前 ${w.temperature.toInt()}℃（${w.weatherDesc}）" else null
        val lines = mutableListOf<String>()
        destInfo?.let { lines.add(it) }
        lines.add(
            if (count > 0) "按「$query」为你找到 $count 套合适搭配" + if (fromAi) "（AI 场景精选）" else ""
            else "没找到适合「$query」的搭配，换个说法试试，或直接看下面的推荐。"
        )
        return lines
    }

    fun clearError() { _error.value = null }

    /** 设置天气并同步更新「推断当前季节」（气温优先，缺失时用日期） */
    private fun applyWeather(w: WeatherInfo) {
        _weather.value = w
        _inferredSeason.value = computeInferredSeason(w)
        // 定位/天气城市变化后，重新判定「生效中的出行计划」（日期内 + 定位到计划城市）
        refreshSavedTravelPlans()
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

/** 截图试穿：衣橱自动补位结果 */
data class ScreenshotAutoMatch(
    /** 搭配推荐（含截图虚拟单品 + 衣橱单品），最多 3 套 */
    val outfits: List<Outfit> = emptyList(),
    /** 最合适的一套里的衣橱单品（补位用） */
    val topWardrobe: List<ClothingItem> = emptyList()
)

/** 出行规划的查询参数（用于「换一批」重算） */
data class TravelQuery(
    val city: String,
    val startDate: String,
    val endDate: String,
    val pref: TripPref
)
