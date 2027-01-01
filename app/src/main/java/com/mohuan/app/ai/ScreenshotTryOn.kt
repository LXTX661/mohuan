package com.mohuan.app.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 截图试同款的「截图衣物识别」：
 * 上传手机截图 → 视觉模型识别截图里有哪些衣物（单件/一套），返回「衣物名称 + 大致位置」。
 * 后续用户选择把哪件（或整套）穿到自己身上，并配合衣橱里的衣服生成试穿图。
 */
data class ScreenshotItem(
    // 在截图里的位置（0~1000 归一化坐标，方便把单品从截图里裁剪出来存为计划清单图片）
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    // 识别出的名称/类别/颜色/风格
    val name: String,
    val category: String,
    val subtype: String = "",
    val color: String = "",
    /** 厚度：薄 / 适中 / 厚 / 加厚（与衣橱「新增衣物」一致） */
    val thickness: String = "",
    /** 是否保暖 */
    val isWarm: Boolean = false,
    /** 季节（可多个）：春季/夏季/秋季/冬季 */
    val seasons: List<String> = emptyList(),
    /** 风格标签（可多个） */
    val styleTags: List<String> = emptyList()
) {
    /** 给模型看的位置描述，如「图片左侧、偏上的位置」 */
    fun positionLabel(): String {
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2
        val h = when { cx < 330 -> "左侧"; cx < 660 -> "中间"; else -> "右侧" }
        val v = when { cy < 330 -> "上方"; cy < 660 -> "中部"; else -> "下方" }
        return "图片${h}${v}"
    }
}

class ScreenshotRecognizer(
    private val client: HunyuanClient = HunyuanClient()
) {
    private val systemPrompt =
        "你是一位电商服装识别专家。用户上传一张手机截图（可能是商品详情页、穿搭博主的照片、电商一件套图等），" +
            "请只识别截图里「正在售卖的衣物 / 模特身上穿的衣物」，排除人像、背景、手机界面、文字、水印、赠品、价格标签等非衣物内容。" +
            "输出 JSON 数组。要求：\n" +
            "1. 如果截图是一整套搭配（模特穿着上装+下装+鞋），把每件单品都单独列出；如果只有一件，只列一件。\n" +
            "2. 每件单品输出字段（和衣橱「新增衣物」的字段一致，必须全部填）：\n" +
            "  - left/top/right/bottom（整数，0~1000 归一化坐标，外接矩形范围）\n" +
            "  - name（简短中文名称，如「白色针织开衫」「黑色直筒西裤」）\n" +
            "  - category（只能取：上装/外套/下装/连衣裙/鞋子/配饰）\n" +
            "  - subtype（细分类型：上装：T恤/衬衫/毛衣/卫衣/针织衫/长袖T恤/Polo衫/背心/保暖内搭/马甲/羽绒马甲；" +
            "外套：羽绒服/棉服/呢大衣/风衣/夹克/牛仔外套/西装外套/针织开衫；下装：牛仔裤/休闲裤/卫裤/西裤/运动裤/工装裤/短裤/半身裙；" +
            "连衣裙：长裙/短裙；鞋子：运动鞋/皮鞋/靴子/休闲鞋/凉鞋/拖鞋；配饰：围巾/帽子/包/手套；无法细分可留空）\n" +
            "  - color（主要颜色，只能取：黑色/白色/灰色/红色/粉色/橙色/黄色/绿色/蓝色/紫色/棕色/米色/卡其色/牛仔蓝/花色/多色/未识别）\n" +
            "  - thickness（厚度，取：薄/适中/厚/加厚）\n" +
            "  - isWarm（是否保暖，true/false：羽绒服、棉服、厚毛衣、加绒卫衣等判 true）\n" +
            "  - seasons（季节数组，可多选，取值：春季/夏季/秋季/冬季）\n" +
            "  - styleTags（风格数组，可多选，取值：休闲/通勤/商务/运动/街头/复古/甜美/优雅/简约/潮流/学院/度假/民族风/户外/正装）\n" +
            "  - stitchNote（可选：这件衣服的特殊细节，一句话：如「袖口黑色」「袖子白色条纹带EMPORIO ARMANI字母」「胸前白色印花」等，没有就留空）\n" +
            "⚠️ 坐标要**只框住这件衣服本身**，不要框到旁边/下面别的衣物：上装的框只到衣服下摆为止（不要把裤子框进来），" +
            "裤子的框从腰部到裤脚（不要把鞋框进来），鞋子的框只到鞋；宁可框得略紧也不要框进别的单品。\n" +
            "3. 只输出 JSON 数组，不要输出任何解释文字、不要 Markdown 代码块。"

    /** 最近一次失败原因（供 UI 透传） */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * 识别截图里的衣物。
     * @return 识别出的衣物列表；失败返回空列表（原因见 [lastError]）
     */
    suspend fun recognize(screenshotPath: String): List<ScreenshotItem> {
        lastError = null
        val b64 = ImageBase64.encode(screenshotPath, maxDim = 1024, quality = 88)
        if (b64 == null) {
            lastError = "截图读取失败，请重新选择图片"
            return emptyList()
        }
        val reply = client.chatWithImage(
            system = systemPrompt,
            userText = "请识别这张截图里的衣物，按 JSON 数组输出，给出每件单品的位置坐标。",
            imageBase64 = b64
        )
        if (reply.isNullOrBlank()) {
            lastError = "识别接口调用失败，请检查网络后重试"
            return emptyList()
        }
        val arr = parseJsonArray(reply)
        val result = mutableListOf<ScreenshotItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "")
            val category = normalizeCategory(o.optString("category", ""))
            val left = o.optInt("left", 100).coerceIn(0, 1000)
            val top = o.optInt("top", 100).coerceIn(0, 1000)
            val right = o.optInt("right", 900).coerceIn(0, 1000)
            val bottom = o.optInt("bottom", 900).coerceIn(0, 1000)
            if (name.isBlank() && category.isBlank()) continue
            // 季节 / 风格 / 厚度等字段和「新增衣物」页的枚举对齐，便于衣橱搭配引擎直接使用
            val seasonsArr = o.optJSONArray("seasons")
            val seasons = mutableListOf<String>()
            if (seasonsArr != null) {
                for (j in 0 until seasonsArr.length()) {
                    val sv = seasonsArr.optString(j, "")
                    if (sv in setOf("春季", "夏季", "秋季", "冬季") && sv !in seasons) seasons.add(sv)
                }
            }
            val styleArr = o.optJSONArray("styleTags")
            val styleTags = mutableListOf<String>()
            // 只保留「合法的风格枚举」，并做同义词归一：
            // 模型经常给「宽松/落肩/卡通印花/费尔岛/北欧风」这类描述词 → 在衣橱搭配的 styleOverlap 里永远匹配不上（衣橱风格是 休闲/通勤/运动…），
            // 导致「风格分恒 0 → 全靠颜色分 → 总配同一条裤子」。这里把常见同义词并到枚举，其余非枚举词丢弃（名字/描述里仍有）。
            val styleAlias = mapOf(
                "休闲风" to "休闲", "休闲" to "休闲", "日常" to "休闲", "基础款" to "休闲",
                "街头风" to "街头", "街头" to "街头", "潮流" to "潮流",
                "运动风" to "运动", "运动" to "运动", "运动休闲" to "运动", "商务休闲" to "通勤",
                "通勤" to "通勤", "商务" to "商务", "正装" to "正装",
                "复古" to "复古", "美式复古" to "复古", "北欧风" to "复古", "费尔岛" to "复古",
                "甜美" to "甜美", "甜美风" to "甜美", "优雅" to "优雅", "简约风" to "简约", "简约" to "简约",
                "学院" to "学院", "度假" to "度假", "度假风" to "度假", "夏威夷风" to "度假",
                "民族风" to "民族风", "户外" to "户外"
            )
            val validStyles = setOf("休闲", "通勤", "商务", "运动", "街头", "复古", "甜美", "优雅", "简约", "潮流", "学院", "度假", "民族风", "户外", "正装")
            if (styleArr != null) {
                for (j in 0 until styleArr.length()) {
                    val sv = styleArr.optString(j, "").trim()
                    val mapped = styleAlias[sv] ?: sv
                    if (mapped in validStyles && mapped !in styleTags) styleTags.add(mapped)
                }
            }
            // 兜底：如果模型只给了非枚举词（如「宽松」「落肩」「卡通印花」），按关键词推断 1 个最接近的风格
            if (styleTags.isEmpty()) {
                val joined = styleArr?.let { arr -> (0 until arr.length()).joinToString(" ") { arr.optString(it, "") } }.orEmpty()
                val guess = when {
                    joined.contains("甜") || joined.contains("可爱") || joined.contains("爱心") -> "甜美"
                    joined.contains("商务") || joined.contains("正装") -> "商务"
                    joined.contains("通勤") -> "通勤"
                    joined.contains("运动") -> "运动"
                    joined.contains("街头") || joined.contains("潮") -> "街头"
                    joined.contains("豪") || joined.contains("度假") || joined.contains("夏威夷") || joined.contains("花卉") -> "度假"
                    joined.contains("复古") || joined.contains("格纹") || joined.contains("印花") || joined.contains("提花") -> "复古"
                    joined.contains("户外") || joined.contains("防风") -> "户外"
                    joined.contains("针织") || joined.contains("Polo") || joined.contains("衬衫") -> "通勤"
                    else -> "休闲"
                }
                styleTags.add(guess)
            }
            val thicknessRaw = o.optString("thickness", "适中")
            val thickness = if (thicknessRaw in setOf("薄", "适中", "厚", "加厚")) thicknessRaw else "适中"
            result.add(
                ScreenshotItem(
                    left = minOf(left, right - 50),
                    top = minOf(top, bottom - 50),
                    right = maxOf(right, left + 50),
                    bottom = maxOf(bottom, top + 50),
                    name = name.ifBlank { category },
                    category = category,
                    subtype = o.optString("subtype", ""),
                    color = o.optString("color", ""),
                    thickness = thickness,
                    isWarm = o.optBoolean("isWarm", false),
                    seasons = seasons,
                    styleTags = styleTags
                )
            )
        }
        if (result.isEmpty()) lastError = "没有识别出截图里的衣物，试试换一张更清晰的截图"
        return result
    }

    private fun normalizeCategory(raw: String): String {
        val t = raw.trim()
        val allowed = listOf("上装", "外套", "下装", "连衣裙", "鞋子", "配饰")
        return allowed.firstOrNull { t.contains(it) } ?: ""
    }

    private fun parseJsonArray(reply: String): JSONArray {
        // 去掉 markdown 代码块与前后文字
        val start = reply.indexOf('[')
        val end = reply.lastIndexOf(']')
        if (start >= 0 && end > start) {
            val sub = reply.substring(start, end + 1)
            runCatching { return JSONArray(sub) }
        }
        // 兜底：可能是单个对象
        val s2 = reply.indexOf('{')
        val e2 = reply.lastIndexOf('}')
        if (s2 >= 0 && e2 > s2) {
            runCatching {
                val o = JSONObject(reply.substring(s2, e2 + 1))
                return JSONArray().put(o)
            }
        }
        return JSONArray()
    }
}
