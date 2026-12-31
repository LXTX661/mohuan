package com.mohuan.app.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 模特试穿：把一套搭配「穿到模特身上」，生成接近实拍的静态照片。
 *
 * 做法（已用真实接口原型验证通过）：
 *  图1 = 模特底图（用户自己的全身照，纯色背景）
 *  图2..N = 这套搭配里的衣物照片（上装/下装/外套/鞋/配饰）
 *  用 skip_llm 自己写 recaption，明确「只替换衣服，保留模特的脸/发型/身材/姿势/背景」，
 *  输出写实照片质感、不要动画。
 *
 * 与 [HunyuanImageGen] 共用同一套 TokenHub Hy-Image-3.5 接口，区别：
 *  - 输入是多张图（模特 + 多件衣物）
 *  - 结果只有 1 张，并且按「搭配指纹」命名 → 同一套搭配可缓存、不重复生成
 */
class HunyuanTryOn {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** 最近一次失败的真实原因（供 UI 透传） */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * 生成一套搭配的试穿图。
     *
     * @param modelPath   模特底图（纯色背景的全身照）本地路径
     * @param items       这套搭配的衣物（按 内搭/上装/外套/下装/连衣裙/鞋/配饰 顺序传入）
     * @param saveDir     保存目录（试穿缓存目录）
     * @param cacheName   缓存文件名（不含扩展名），同一套搭配固定不变 → 命中缓存不重复消耗算力
     * @return 成功返回图片本地路径；失败返回 null（原因见 [lastError]）
     */
    suspend fun generate(
        modelPath: String,
        items: List<Pair<String, String>>, // (photoPath, 角色+描述，如 "上装-白色卫衣")
        saveDir: File,
        cacheName: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            lastError = null
            val modelFile = File(modelPath)
            if (!modelFile.exists()) {
                lastError = "模特底图不存在，请先设置模特照片"
                return@withContext null
            }

            // 命中缓存：同一套搭配直接返回，不重复消耗算力
            saveDir.mkdirs()
            val cacheFile = File(saveDir, "$cacheName.jpg")
            if (cacheFile.exists() && cacheFile.length() > 0) {
                return@withContext cacheFile.absolutePath
            }

            // 模特底图：保留较高分辨率（1600 长边）以提升试穿图清晰度。
            // 之前的 1024 长边压缩过多，导致生成结果放大后模糊（用户反馈）。
            val modelB64 = ImageBase64.encode(modelPath, maxDim = 2048, quality = 92)
            if (modelB64 == null) {
                lastError = "模特底图读取失败，请重新设置模特照片"
                return@withContext null
            }

            // 衣物图片：同步提升到 1280 长边 / 品质 90，细节更清楚
            val itemB64s = items.mapNotNull { (path, _) ->
                ImageBase64.encode(path, maxDim = 1280, quality = 90)
            }
            if (itemB64s.isEmpty()) {
                lastError = "这套搭配里没有可用的衣物照片"
                return@withContext null
            }

            // 构造「要换哪些部位」的指令：按衣物角色说明，让模型知道必须换、换在哪里
            val itemDesc = items.joinToString("；") { (_, desc) -> desc }
            val prompt = buildTryOnPrompt(itemDesc, itemB64s.size)
            composeTryOn(modelB64, itemB64s, prompt, cacheFile)
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /**
     * 通用试穿：图1 用户全身照 + 图2..N 衣物参考图 + 自定义换装指令。
     * 用于「截图试同款」（把截图里的衣物 + 衣橱里的搭配穿到自己身上）。
     */
    suspend fun generateWithPrompt(
        modelPath: String,
        itemPaths: List<String>,
        itemDescs: List<String>,
        saveDir: File,
        cacheName: String,
        extraPrompt: String = "",
        strictSingleLayer: Boolean = false,
        /** 模特底图里原来穿的衣服颜色/款式（如「黑色毛衣、灰色运动裤、白色运动鞋」），用于点明「这些要被替换」 */
        modelOutfit: String = "",
        /** 这次要换上的衣橱裤子描述（如「黑色西装长裤」），空 = 不写替换句 */
        newPants: String = "",
        /** 这次要换上的衣橱鞋子描述（如「白色运动鞋」），空 = 不写替换句 */
        newShoes: String = ""
    ): String? = withContext(Dispatchers.IO) {
        try {
            lastError = null
            if (!File(modelPath).exists()) {
                lastError = "模特底图不存在，请先设置模特照片"
                return@withContext null
            }
            saveDir.mkdirs()
            val cacheFile = File(saveDir, "$cacheName.jpg")
            if (cacheFile.exists() && cacheFile.length() > 0) {
                return@withContext cacheFile.absolutePath
            }
            val modelB64 = ImageBase64.encode(modelPath, maxDim = 2048, quality = 92)
            if (modelB64 == null) {
                lastError = "模特底图读取失败，请重新设置模特照片"
                return@withContext null
            }
            val itemB64s = itemPaths.mapNotNull { ImageBase64.encode(it, maxDim = 1280, quality = 90) }
            if (itemB64s.isEmpty()) {
                lastError = "没有可用的参考衣物图片"
                return@withContext null
            }
            val prompt = if (strictSingleLayer) {
                // 截图试穿：图1 模特底图 + 图2..N 参考衣物（第一张是截图单品，后面是衣橱配合单品/整张截图中的其它单品）
                // 实测（2026-12-31，20 上衣 + 20 裤子对照实验）：短、肯定句为主的模板最稳：
                //  - 旧 prompt 里反复「不要保留任何颜色」+ 重复描述旧衣细节 → 模型把底图旧衣的灰肩/袖字带带到新衣服上；
                //  - 改成「请把上衣换成图2的X」「图2之外的颜色和装饰一律不加」后 20/20 上衣无残留、深棕罗纹正确保留。
                val oldDesc = if (modelOutfit.isNotBlank()) modelOutfit else "模特身上原来的衣服"
                val sb = StringBuilder()
                sb.append("这是一张真实照片：保留图1模特的脸、发型、身材、姿势、站姿和背景。")
                // 第一张图 = 截图单品（或整张截图）；后续同类图 = 截图里的其它单品；衣橱单品按「上装/下装/鞋子」单独说明
                val shotDescs = itemDescs.filter { !it.contains("来自衣橱") }
                val wardrobeDescs = itemDescs.filter { it.contains("来自衣橱") }
                val mainShot = shotDescs.firstOrNull().orEmpty()
                val extraShots = shotDescs.drop(1)
                sb.append("请把模特身上的上衣换成图2的${mainShot}。")
                if (extraShots.isNotEmpty()) sb.append("画面里还有：${extraShots.joinToString("；")}。")
                if (newPants.isNotBlank() || newShoes.isNotBlank() || wardrobeDescs.isNotEmpty()) {
                    sb.append("图1原来穿的是「${oldDesc}」。")
                    if (newPants.isNotBlank()) sb.append("裤子换成【${newPants}】。")
                    if (newShoes.isNotBlank()) sb.append("鞋子换成【${newShoes}】。")
                    // 衣橱里的其它单品（内搭/外套等）也按参考图画
                    val otherWardrobe = wardrobeDescs.filterNot { it.contains("下装") || it.contains("鞋子") }
                    if (otherWardrobe.isNotEmpty()) sb.append("另外搭配：${otherWardrobe.joinToString("；")}。")
                }
                sb.append("图2衣服的领口、袖子、袖口、下摆、衣身全部按图2的颜色和图案画，图2之外的颜色和装饰一律不加。")
                sb.append("写实商业摄影，自然光，布料纹理清晰，背景不变。")
                sb.toString() + extraPrompt
            } else {
                buildTryOnPrompt(itemDescs.joinToString("；"), itemB64s.size) + extraPrompt
            }
            composeTryOn(modelB64, itemB64s, prompt, cacheFile)
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /**
     * 通用试穿：图1 用户全身照 + 图2..N 衣物参考图 + 自定义换装指令。
     * 用于「截图试同款」（把截图里的衣物 + 衣橱里的搭配穿到自己身上）。
     */
    suspend fun generateWithPrompt(
        modelPath: String,
        itemPaths: List<String>,
        itemDescs: List<String>,
        saveDir: File,
        cacheName: String,
        extraPrompt: String = "",
        strictSingleLayer: Boolean = false,
        /** 模特底图里原来穿的衣服颜色/款式（如「黑色毛衣、灰色运动裤、白色运动鞋」），用于点明「这些要被替换」 */
        modelOutfit: String = "",
        /** 这次要换上的衣橱裤子描述（如「黑色西装长裤」），空 = 不写替换句 */
        newPants: String = "",
        /** 这次要换上的衣橱鞋子描述（如「白色运动鞋」），空 = 不写替换句 */
        newShoes: String = ""
    ): String? = withContext(Dispatchers.IO) {
        try {
            lastError = null
            if (!File(modelPath).exists()) {
                lastError = "模特底图不存在，请先设置模特照片"
                return@withContext null
            }
            saveDir.mkdirs()
            val cacheFile = File(saveDir, "$cacheName.jpg")
            if (cacheFile.exists() && cacheFile.length() > 0) {
                return@withContext cacheFile.absolutePath
            }
            val modelB64 = ImageBase64.encode(modelPath, maxDim = 2048, quality = 92)
            if (modelB64 == null) {
                lastError = "模特底图读取失败，请重新设置模特照片"
                return@withContext null
            }
            val itemB64s = itemPaths.mapNotNull { ImageBase64.encode(it, maxDim = 1280, quality = 90) }
            if (itemB64s.isEmpty()) {
                lastError = "没有可用的参考衣物图片"
                return@withContext null
            }
            val prompt = if (strictSingleLayer) {
                // 截图试穿：用「图2 = 截图这件」的短肯定句模板（实测最稳）
                // itemDescs: 前面是截图单品（来自截图…），后面是衣橱配合品（「下装-黑色休闲裤（来自衣橱）」）
                val shotDescs = itemDescs.filter { !it.contains("来自衣橱") }
                val wardrobeDescs = itemDescs.filter { it.contains("来自衣橱") }
                val mainShot = shotDescs.firstOrNull().orEmpty()
                val extra = shotDescs.drop(1).joinToString("；") { it }
                val oldDesc = if (modelOutfit.isNotBlank()) modelOutfit else "模特身上原来的衣服"
                val sb = StringBuilder()
                sb.append("这是一张真实照片：保留图1模特的脸、发型、身材、姿势、站姿和背景。")
                sb.append("请把模特身上的上衣换成图2的${mainShot}。")
                if (extra.isNotBlank()) sb.append("画面里还有：${extra}。")
                if (newPants.isNotBlank() || newShoes.isNotBlank() || wardrobeDescs.isNotEmpty()) {
                    sb.append("图1原来穿的是「${oldDesc}」。")
                    if (newPants.isNotBlank()) sb.append("裤子换成【${newPants}】。")
                    if (newShoes.isNotBlank()) sb.append("鞋子换成【${newShoes}】。")
                }
                sb.append("图2衣服的领口、袖子、袖口、下摆、衣身全部按图2的颜色和图案画，图2之外的颜色和装饰一律不加。")
                sb.append("写实商业摄影，自然光，布料纹理清晰，背景不变。")
                sb.toString() + extraPrompt
            } else {
                buildTryOnPrompt(itemDescs.joinToString("；"), itemB64s.size) + extraPrompt
            }
            composeTryOn(modelB64, itemB64s, prompt, cacheFile)
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /**
     * 截图专用试穿：图1 模特底图 + 图2 截图原图（截图中衣物以图2为参考） + 衣橱配合衣物。
     * 适合「截图试同款」：模型可以看着截图里的整套搭配来还原。
     */
    suspend fun generateFromScreenshot(
        modelPath: String,
        screenshotPath: String,
        wardrobePaths: List<String>,
        wardrobeDescs: List<String>,
        saveDir: File,
        cacheName: String,
        tryModeDesc: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            lastError = null
            if (!File(modelPath).exists()) {
                lastError = "模特底图不存在，请先设置模特照片"
                return@withContext null
            }
            saveDir.mkdirs()
            val cacheFile = File(saveDir, "$cacheName.jpg")
            val modelB64 = ImageBase64.encode(modelPath, maxDim = 2048, quality = 92)
            if (modelB64 == null) {
                lastError = "模特底图读取失败，请重新设置模特照片"
                return@withContext null
            }
            val shotB64 = ImageBase64.encode(screenshotPath, maxDim = 1280, quality = 90)
            if (shotB64 == null) {
                lastError = "截图读取失败，请重新选择图片"
                return@withContext null
            }
            val wardrobeB64s = wardrobePaths.mapNotNull { ImageBase64.encode(it, maxDim = 1280, quality = 90) }
            val b64s = mutableListOf(shotB64)
            b64s.addAll(wardrobeB64s)
            val mainShot = "截图里的衣服"
            val newPants = wardrobeDescs.firstOrNull { it.startsWith("下装") }?.substringAfter("-")?.substringBefore("（来自衣橱）") ?: ""
            val newShoes = wardrobeDescs.firstOrNull { it.startsWith("鞋子") }?.substringAfter("-")?.substringBefore("（来自衣橱）") ?: ""
            val sb = StringBuilder()
            sb.append("这是一张真实照片：保留图1模特的脸、发型、身材、姿势、站姿和背景。")
            sb.append("请把模特身上的衣服换成图2的${mainShot}。")
            if (wardrobeDescs.isNotEmpty()) {
                if (newPants.isNotBlank()) sb.append("裤子换成【${newPants}】。")
                if (newShoes.isNotBlank()) sb.append("鞋子换成【${newShoes}】。")
            }
            sb.append("图2衣服的领口、袖子、袖口、下摆、衣身全部按图2的颜色和图案画，图2之外的颜色和装饰一律不加。")
            sb.append("写实商业摄影，自然光，布料纹理清晰，背景不变。")
            val prompt = sb.toString() + "【本次试穿范围】$tryModeDesc"
            composeTryOn(modelB64, b64s, prompt, cacheFile)
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /** 试穿核心指令（图1 = 模特底图，图2.. = 衣物参考图） */
    private fun buildTryOnPrompt(itemDesc: String, extraImageCount: Int): String {
        // 穿搭层级（从里到外）：内搭 → 上装 → 马甲（中间层）→ 外套 → 下装 → 鞋。
        // 用户反馈的真实错误：马甲被穿在了羽绒服外面（实际生活里马甲应穿在羽绒服里面、内搭外面）。
        // 这里把层级顺序写死进指令，防止模型乱套。
        val layerHint =
            "【穿搭层级 · 从里到外严格按顺序穿】" +
                "内搭（最贴身衣层）→ 上装 → 马甲/羽绒马甲（中间层）→ 外套（羽绒服/大衣等最外层）→ 下装 → 鞋子。" +
                "马甲/羽绒马甲必须穿在所有外套的里面：它压在外套下面，只从外套的开襟/领口露出；" +
                "绝对不能把马甲套在羽绒服/外套外面！反过来，外套是最外面一层，要盖在马甲和上装外面。" +
                "穿马甲时，马甲里面必须能看到一件内搭/上装（领口/袖口自然露出），不能光着穿马甲。" +
                "如果同一套里同时有「马甲」和「外套」，画面中必须能看到：内搭 → 马甲 → 外套，三层依次叠穿。" +
                "全身只有下装处能看到裤子、脚上是鞋子，不要出现重复的衣物或错位的叠穿。"

        return "这是一张真实照片：图1是同一位站在纯色背景前的模特（保留他的脸、发型、身材、姿势、站姿和背景完全不变）。" +
            "请把模特身上的衣服，换成图2~图${extraImageCount + 1}中对应的衣物：${itemDesc}。" +
            layerHint +
            "【换装要求】只替换指定部位的衣物，其他部位（脸、头发、手、没被替换的衣物、背景）保持原样；" +
            "换上的衣物要自然贴合模特的身体——衣长、袖长、肩宽、裤长随模特体型自然变化，走路/站立时的垂坠和轻微褶皱要真实；" +
            "衣物的颜色、款式、材质、图案、纽扣、拉链等细节必须与对应参考图一致，不要改成别的颜色或款式。" +
            "【严禁凭空添加衣物 · 重要】模特底图（图1）里原本穿的衣服，凡是本次没有列在图2~图${extraImageCount + 1}中的，" +
            "都必须**从画面里去掉**，不能保留原来的样子！\n" +
            "特别注意：如果图1的模特里面穿了一件内搭（毛衣/花毛衣/衬衫/卫衣等），而这次提供的衣物里没有包含「内搭」这一件，" +
            "就**不要在画面里保留那件旧内搭**——要么把它去掉（领口处只保留新上装/外套），要么只露出本次提供的那件上装。" +
            "**绝不允许保留图1里原有的衣服**（例如模特底图里原本的花毛衣被保留下来，让它看起来像衣橱里其实没有的衣物）。\n" +
            "画面里出现的衣物，只能是「参考图2~图${extraImageCount + 1}提供的衣物」+「完整的身体（脸/手/脚）」；" +
            "不要添加任何没有提供的衣物，也不要保留底图里原有的衣物。" +
            "【画面质感】写实商业摄影风格，自然光线，布料有真实纹理，画面干净，**超高清晰度、细节丰富**" +
            "（衣物的缝线、拉链、纽扣、褶皱、材质纹理和模特的脸部五官、发丝都清晰锐利，不要糊、不要低清、不要涂抹感）；" +
            "绝对不要卡通、插画、3D 渲染、动画或夸张美颜效果。" +
            "【背景】保持图1的纯色背景不变，不要加任何杂物。"
    }

    /** 调用图生图接口并下载结果到 [cacheFile] */
    private suspend fun composeTryOn(
        modelB64: String,
        itemB64s: List<String>,
        prompt: String,
        cacheFile: File
    ): String? {
        val userContent = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$modelB64"))
            })
            itemB64s.forEach { b64 ->
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                })
            }
        }

        val body = JSONObject().apply {
            put("model", "hy-image-v3.5")
            put("task_type", "image2image")
            put("generation_mode", "single_non_local_edit")
            put("skip_llm", JSONObject().put("value", true))
            put("resize_max_pixels", 4194304)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userContent)
                })
                put(JSONObject().apply {
                    put("role", "assistant")
                    put("tool_calls", JSONArray().apply {
                        put(JSONObject().apply {
                            put("id", "generate@call_0")
                            put("type", "function")
                            put("function", JSONObject().apply {
                                put("name", "generate")
                                put("arguments", JSONObject().apply {
                                    put("recaption", prompt)
                                    // 0 = 模特底图，1..N = 各件衣物
                                    put("source_image_indices_list", JSONArray().apply {
                                        put(0)
                                        for (i in 1..itemB64s.size) put(i)
                                    })
                                }.toString())
                            })
                        })
                    })
                })
            })
        }

        val request = Request.Builder()
            .url(HunyuanConfig.IMAGE_BASE_URL)
            .addHeader("Authorization", "Bearer ${HunyuanConfig.API_KEY}")
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        val reply = client.newCall(request).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                lastError = parseErrorMessage(text, resp.code)
                return null
            }
            text
        }

        val url = parseImageUrl(reply)
        if (url.isBlank()) {
            lastError = "试穿接口未返回图片，请稍后重试"
            return null
        }

        // 下载图片（接口返回 http，强制转 https）
        val httpsUrl = if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
        val imgReq = Request.Builder().url(httpsUrl).get().build()
        val bytes = client.newCall(imgReq).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.bytes()
        }
        if (bytes == null || bytes.isEmpty()) {
            lastError = "试穿图片下载失败，请检查网络后重试"
            return null
        }
        cacheFile.writeBytes(bytes)
        return cacheFile.absolutePath
    }

    private fun parseErrorMessage(text: String, code: Int): String {
        return try {
            val json = JSONObject(text)
            val err = json.optJSONObject("error")
            val zh = err?.optString("message_zh", "") ?: ""
            val en = err?.optString("message", "") ?: ""
            when {
                zh.isNotBlank() -> zh
                en.isNotBlank() -> en
                else -> "服务返回错误（HTTP $code）"
            }
        } catch (e: Exception) {
            "服务返回错误（HTTP $code）"
        }
    }

    private fun parseImageUrl(jsonText: String): String {
        return try {
            val json = JSONObject(jsonText)
            val dataArr = json.optJSONArray("data")
            if (dataArr != null) {
                for (i in 0 until dataArr.length()) {
                    val u = dataArr.optJSONObject(i)?.optString("url") ?: ""
                    if (u.isNotBlank()) return u
                }
            }
            val choices = json.optJSONArray("choices")
            choices?.optJSONObject(0)?.optJSONObject("delta")?.optJSONObject("image")?.optString("url") ?: ""
        } catch (e: Exception) {
            ""
        }
    }
}
