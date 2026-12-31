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
            val itemDesc = itemDescs.joinToString("；")
            val prompt = if (strictSingleLayer) {
                buildScreenshotReplacePrompt(modelOutfit, newPants, newShoes, itemDesc, itemB64s.size) + extraPrompt
            } else {
                buildTryOnPrompt(itemDesc, itemB64s.size) + extraPrompt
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
            val refs = buildString {
                append("图2 是用户手机截图（其中的衣物是本次要试穿的同款，请严格按照图2里的款式/颜色/材质还原到模特身上）；")
                if (wardrobeDescs.isNotEmpty()) {
                    append("图3~图${b64s.size + 1} 是衣橱里要配合搭配的衣物：${wardrobeDescs.joinToString("；")}。")
                }
            }
            // 也用新的替换式指令（肯定句），并传入衣橱描述
            val newPants = wardrobeDescs.firstOrNull { it.startsWith("下装") }?.substringAfter("-")?.substringBefore("（来自衣橱）") ?: ""
            val newShoes = wardrobeDescs.firstOrNull { it.startsWith("鞋子") }?.substringAfter("-")?.substringBefore("（来自衣橱）") ?: ""
            val basePrompt = buildScreenshotReplacePrompt("", newPants, newShoes, refs, b64s.size)
            val prompt = basePrompt + "【本次试穿范围】$tryModeDesc"
            composeTryOn(modelB64, b64s, prompt, cacheFile)
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /**
     * 截图试穿专用严格指令：不做「内搭→上装→马甲→外套」的层级叠穿，
     * 截图的衣服就是画面主角，绝不允许出现没提供的衣物（之前模型把截图里模特身上的马甲/外套搬到了生成图里）。
     * 只配的衣橱单品（按截图类型选好的）必须原样出现。
     *
     * 关键：裤子/鞋子**必须**用「来自衣橱」的那几件，不能沿用截图里模特身上穿的那条裤子/那双鞋。
     */
    private fun buildScreenshotStrictPrompt(itemDesc: String, extraImageCount: Int): String {
        return "这是一张真实照片：图1是同一位站在纯色背景前的模特（保留他的脸、发型、身材、姿势、站姿和背景完全不变）。" +
            "请把模特身上的衣服，换成下面列出的衣物：${itemDesc}。" +
            "【最高优先级 · 只允许出现这些衣物】画面里只能出现上面列出的衣物（图2~图${extraImageCount + 1}里提供的）和完整的身体（脸/手/脚）；" +
            "**绝对不能**出现任何没有列出的衣物、马甲、外套、内搭、配饰——尤其不要把截图里模特自己穿的马甲/外套/别的衣服搬进来！" +
            "【主角规则】截图里的这件衣服必须**完整穿在最外层**：不要在外面再套外套或马甲，衣领、袖子、衣身、图案、颜色都要能被完整看到；" +
            "只有一件衣物时，模特身上就只穿这一件 + 下装 + 鞋。" +
            "【严禁凭空添加衣物 · 重要】模特底图（图1）里原本穿的衣服，凡是没有列在图2~图${extraImageCount + 1}中的，都必须从画面里去掉，不能保留；" +
            "截图里模特身上的其它衣物（马甲/外套/内搭等）也不能出现，除非它在本次列出的衣物里。" +
            "【换装要求】换上的衣物要自然贴合模特的身体——衣长、袖长、肩宽、裤长随模特体型自然变化，垂坠和轻微褶皱要真实；" +
            "【1:1 复刻 · 最重要的细节要求】衣物的颜色（主色 + 辅色/拼接色）、花型图案（花纹的形状、大小、排布）、领型、袖口与下摆的罗纹/拼接颜色、材质纹理，必须与原参考图**完全一致**：" +
            "原图是什么颜色就用什么颜色（不要调深浅、不要换成同色系的近似色，更不要改成纯色）；原图有什么拼接（如深棕色领口/袖口/下摆罗纹）就必须保留这些拼接；" +
            "原图是什么花型（如满印几何花纹）就保留什么花型，不要简化、不要丢掉图案、不要改成别的图案或素色；" +
            "原图是针织就针织、是卫衣布就卫衣布，不要换成别的质地。" +
            "【画面质感】写实商业摄影风格，自然光线，布料有真实纹理，画面干净，**超高清晰度、细节丰富**" +
            "（衣物缝线、拉链、纽扣、褶皱、材质纹理和模特五官、发丝都清晰锐利，不要糊、不要低清、不要涂抹感）；" +
            "绝对不要卡通、插画、3D 渲染、动画或夸张美颜效果。" +
            "【背景】保持图1的纯色背景不变，不要加任何杂物。"
    }

    /**
     * 截图试穿 + 「图1旧衣物 → 新衣物」替换版（实测有效版）：
     *
     * 实测（2026-12-31，hy-image-v3.5 single_non_local_edit）：
     *  - 只写「**不能**沿用图1的灰裤白鞋」→ 模型照抄底图灰裤白鞋（否定指令无效）；
     *  - 改成「把裤子换成【深蓝色直筒牛仔裤】，鞋子换成【黑色帆布鞋】」→ 模型确实换掉了。
     * 所以这里用**肯定句**逐件写出「图1旧的是 X / 请换成 Y」，而不是只说「不要保留 X」。
     *
     * @param modelOutfit 图1模特原本穿的衣服（颜色/款式描述），用于点明「旧的是什么」
     * @param newPants    这次要换成的裤子描述（来自衣橱），如「黑色西装长裤」
     * @param newShoes    这次要换成的鞋子描述（来自衣橱），如「白色运动鞋」
     */
    private fun buildScreenshotReplacePrompt(
        modelOutfit: String,
        newPants: String,
        newShoes: String,
        itemDesc: String,
        extraImageCount: Int
    ): String {
        val oldDesc = if (modelOutfit.isNotBlank()) modelOutfit else "灰色运动裤、白色运动鞋"
        val sb = StringBuilder()
        // 1) 基础描述：短、肯定句为主（长段落里否定句太多会把模型带偏）
        sb.append("这是一张真实照片：图1是站在纯色背景前的模特（保留他的脸、发型、身材、姿势、站姿和背景）。")
        sb.append("请把模特身上的衣服，换成下面列出的衣物：${itemDesc}。")
        sb.append("画面里出现的衣物就是这些（图2~图${extraImageCount + 1}提供的）+ 模特本人的脸和手。")
        // 2) 核心：把底图旧衣服逐件换成新的（肯定句）
        sb.append("【最重要：把图1的旧衣服换成新的】图1模特原本穿的是「${oldDesc}」。")
        if (newPants.isNotBlank()) {
            sb.append("请把图1模特的裤子**换成**【${newPants}】（就是参考图里标注「来自衣橱 · 下装」的那张，颜色/裤型/长度/材质以它为准）。")
        }
        if (newShoes.isNotBlank()) {
            sb.append("请把图1模特的鞋子**换成**【${newShoes}】（就是参考图里标注「来自衣橱 · 鞋子」的那张，颜色/款式以它为准）。")
        }
        sb.append("换完之后，图1原来的${oldDesc}就全部被新衣物替换掉了；画面里的裤子/鞋子按上面新换的颜色和款式画。")
        // 2.5) 上衣也要整体换掉（重点：图1旧上衣的袖子/袖口颜色可能被带过来）
        // 实测：白色卫衣生成出来袖子/袖口变黑，是因为图1底图的旧上衣袖子有黑色 → 需要明确说「旧上衣的颜色也换掉」
        sb.append("图1的旧上衣也整体换成截图这件：旧上衣的颜色、袖子、袖口、领口、下摆的颜色都按截图这件重新画，" +
            "**旧上衣身上的任何颜色都不要保留**（比如旧上衣袖口/袖子是黑色的，换成截图这件之后袖口和袖子就是截图这件本身的颜色）。" +
            // 实测（2026-12-31）：底图上衣原本袖子两侧有黑色字母织带（EA7），生成的毛衣袖子上也被带了两条织带 →
            // 必须连「图案/装饰」也说清楚要按截图这件来，截图这件没有就不要画。
            "旧上衣上的**图案/条纹/字母织带/Logo/印花装饰**也一律按截图这件来画：截图这件袖子是素色就画素色，截图这件没有的装饰**一个都不要加到新衣服上**" +
            "（例如旧上衣袖子两侧有黑色字母织带、旧上衣袖口有黑色拼色——换成截图这件之后这些都不存在，整件袖子就是截图这件本身的样子）。")
        // 3) 主角规则（肯定句）
        sb.append("截图里的这件衣服完整穿在最外层，衣领、袖子、衣身、图案、颜色都完整可见。")
        // 4) 复刻细节
        sb.append("衣物的颜色（主色/辅色/拼接色）、花型图案、领型、袖口下摆的罗纹、材质、Logo 都和原参考图一致；原图是什么颜色就画什么颜色。")
        sb.append("【画面质感】写实商业摄影，自然光线，布料有真实纹理，超高清晰度，细节锐利。")
        return sb.toString()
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
