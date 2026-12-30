package com.mohuan.app.ai

import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.recommend.OutfitAi
import com.mohuan.app.weather.WeatherInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * 混元 AI 搭配增强器：实现 [OutfitAi] 接口。
 *
 * 升级版（v2.24.0）：
 *  - 会上传「候选搭配中涉及的衣物照片」给多模态模型（hy4-flash 视觉理解），
 *    让 AI **以图片实际看到的颜色、款式、面料、风格为主**来判断，录入的基本信息仅作辅助。
 *  - 每套搭配输出：是否合理 valid + 自然理由 reason + 风格 style + 适用场景 scenes（可多个）。
 *
 * 容错：AI 调用失败或返回无法解析时，原样返回候选结果，绝不中断推荐主流程。
 */
class HunyuanOutfitAi : OutfitAi {

    private val client = HunyuanClient()

    private val systemPrompt = """
        你是一位审美在线的专业穿搭顾问。用户会给你：当前天气、衣橱衣物清单（含图片）、以及若干套候选搭配（每套列出具体衣物及其角色：内搭/上装/马甲/外套/下装/鞋子，含颜色/厚度/风格，并标注每件对应的是第几张图片）。

        ⚠️ 重点：你会同时收到这些衣物的「照片」。**请优先看你从照片里实际看到的颜色、款式、面料、版型、印花来判断**，文字里的「颜色/细分/风格」只是用户录入的信息，可能有偏差或过时——以图片为准，文字为辅。

        你的任务分三步：
        第一步【合理性校验】——逐套检查有没有硬伤，有则 valid=false：
        - 结构残缺：缺少上装或缺少下装（裤子/裙子）
        - 荒谬叠穿：内搭和外层上装是同类厚衣物（如「毛衣+毛衣」「卫衣+卫衣」），或穿了两件厚外套
        - **叠穿层级错误（重点）**：正确层级从里到外是 内搭 → 上装 → 马甲/羽绒马甲 → 外套 → 下装 → 鞋。
          马甲/羽绒马甲是「中间层」，必须穿在外套里面、内搭外面；**绝不能把马甲穿在羽绒服等外套外面**；
          穿马甲时里面必须有一件内搭/上装（不能光着穿马甲）。若一套里「马甲被当成最外层」或「马甲+外套层级颠倒」，判 valid=false。
        - 与天气/季节矛盾：严寒只穿短袖、炎热叠穿羽绒服；「夏季」推荐里出现毛衣/羽绒服/厚裤
        - 鞋子季节不符：冬天/低温却配了凉鞋、拖鞋、单薄的夏季鞋；夏天却配雪地靴/厚靴（按气温判断，明显不合适的鞋判 valid=false）
        - 明显撞色：饱和互补色硬碰（红+绿、黄+紫、橙+蓝等）

        第二步【审美评分】——按真实时尚审美给合理搭配排序（越靠前越推荐）：
        - 色彩：中性色（黑白灰米卡其）打底+一个点缀色最稳；同色系/邻近色柔和；全身颜色≤3种
        - 风格统一：运动配运动、通勤配通勤；避免「运动+商务」「街头+正装」这类冲突
        - 厚薄协调：上下装厚薄相近，鞋的风格与整体一致
        - 场合与季节：与指定季节/气温契合

        第三步【挑选与润色】——从合理搭配里挑出最协调的 3~5 套（按推荐度从高到低排序），为每套输出：
        - reason：一句自然、口语化的推荐理由（30字内，如「灰+白基础上衣，蓝色牛仔提亮，清爽利落」）
        - style：这套搭配的风格（2~3 个词，如「休闲简约」「通勤知性」「甜酷街头」「运动活力」）
        - scenes：这套搭配适合的场景数组（**尽量多写，3~6 个**，如 ["上班通勤","周末逛街","朋友聚会","咖啡厅","日常出行"]）

        严格只输出 JSON 数组，不要任何其他文字。每套候选都要出现（valid 标记合理与否），index 是候选序号从 0 开始：
        [
          {"index": 0, "valid": true, "reason": "黑白灰打底配牛仔裤，清爽利落", "style": "休闲简约", "scenes": ["上班通勤","周末逛街","朋友聚会","日常出行"]},
          {"index": 1, "valid": false, "reason": "", "style": "", "scenes": []},
          {"index": 2, "valid": true, "reason": "米色+卡其同色系，温柔耐看", "style": "温柔通勤", "scenes": ["上班通勤","约会","咖啡厅","家长会"]}
        ]
    """.trimIndent()

    override suspend fun enhance(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        season: Season?,
        profileText: String
    ): List<Outfit> {
        if (candidates.isEmpty()) return candidates

        // 1. 收集「候选搭配涉及的衣物」去重后的图片清单（限制数量，控制耗时/体积）
        val imageItems = collectImageItems(candidates)
        val imageIndex: Map<Long, Int> = imageItems.mapIndexed { i, it -> it.id to i }.toMap() // 衣物id → 第几张图(0基)
        // 图片解码压缩放 IO 线程（800px + JPEG 80%，兼顾识别清晰度与请求体积）
        val images = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            imageItems.mapNotNull { item ->
                ImageBase64.encode(item.photoPath, maxDim = 800, quality = 80)?.let { b64 -> b64 to ImageBase64.JPEG_MIME }
            }
        }

        val userPrompt = buildPrompt(wardrobe, weather, candidates, season, imageIndex, profileText)

        // 2. 有图就走多模态，没图（图片都编码失败）退回纯文本
        val reply = if (images.isNotEmpty()) {
            client.chatWithImages(systemPrompt, userPrompt, images)
        } else {
            client.chat(systemPrompt, userPrompt)
        } ?: return candidates

        val parsed = parseReply(reply)
        if (parsed.isEmpty()) return candidates

        // 3. 用 AI 返回结果：过滤不合理；按 AI 顺序重排 + 回填 reason / style / scenes
        val byIndex = candidates.mapIndexed { i, o -> i to o }.toMap()
        val enhanced = mutableListOf<Outfit>()
        for (p in parsed) {
            if (!p.valid) continue
            val outfit = byIndex[p.index] ?: continue
            enhanced.add(
                outfit.copy(
                    reason = p.reason.ifBlank { outfit.reason },
                    style = p.style.ifBlank { outfit.style },
                    scenes = p.scenes.ifEmpty { outfit.scenes }
                )
            )
        }
        // 未被 AI 明确判定为不合理的搭配，按原顺序排在后面（兜底）
        val handledIdx = parsed.map { it.index }.toSet()
        candidates.forEachIndexed { i, o ->
            if (i !in handledIdx) enhanced.add(o)
        }
        return enhanced.ifEmpty { candidates }
    }

    private val scenarioPrompt = """
        你是一位穿搭顾问。用户会给你：当前天气、候选搭配清单（每套含衣物角色、颜色、风格、以及图片对应关系），以及用户输入的一句话「场景需求」（例如「去上班」「约会」「去海边玩」「参加面试」「运动健身」「去海边」等）。
        你会同时收到候选搭配涉及的衣服照片，请**优先看照片里实际的样式/颜色/风格**判断，文字信息为辅。

        你的任务：从候选搭配里挑出**最适合该场景**的搭配（0~5 套），按适合程度从高到低排序，并为每套写一句简短理由（30字内，说明为什么适合这个场景）。
        如果某套完全不适合该场景，就不要选它。若没有任何一套适合，就返回空数组 []。

        严格只输出 JSON 数组，不要任何其他文字，index 是候选序号从 0 开始：
        [
          {"index": 3, "reason": "商务感强的西装+皮鞋，适合面试场合"},
          {"index": 0, "reason": "整洁干净的休闲搭配，通勤也方便"}
        ]
    """.trimIndent()

    override suspend fun filterByScenario(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        scenario: String,
        season: Season?
    ): List<Outfit> {
        if (candidates.isEmpty() || scenario.isBlank()) return emptyList()

        // 1. 收集候选搭配涉及的衣物图片（复用 enhance 的逻辑）
        val imageItems = collectImageItems(candidates)
        val imageIndex: Map<Long, Int> = imageItems.mapIndexed { i, it -> it.id to i }.toMap()
        val images = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            imageItems.mapNotNull { item ->
                ImageBase64.encode(item.photoPath, maxDim = 800, quality = 80)?.let { b64 -> b64 to ImageBase64.JPEG_MIME }
            }
        }

        // 2. 构造用户提示：天气 + 目标场景 + 候选清单
        val sb = StringBuilder()
        sb.append("【当前天气】城市：${weather.cityName}，${weather.weatherDesc}，")
        sb.append("当前气温 ${weather.temperature.toInt()}℃。\n")
        if (season != null) sb.append("【季节】${season.label}\n")
        sb.append("【用户的场景需求】「$scenario」\n\n")
        sb.append("【候选搭配】共 ${candidates.size} 套（序号从 0 开始，括号里是图号）：\n")
        candidates.forEachIndexed { i, o ->
            val parts = mutableListOf<String>()
            fun ref(it: ClothingItem): String {
                val imgNo = imageIndex[it.id]?.let { n -> "@图${n + 1}" } ?: ""
                return "${it.subtype.ifBlank { it.category }}(${it.color})$imgNo"
            }
            o.inner?.let { parts.add("内搭:${ref(it)}") }
            o.top?.let { parts.add("上装:${ref(it)}") }
            o.vest?.let { parts.add("马甲:${ref(it)}") }
            o.outerwear?.let { parts.add("外套:${ref(it)}") }
            o.bottom?.let { parts.add("下装:${ref(it)}") }
            o.dress?.let { parts.add("连衣裙:${ref(it)}") }
            o.shoes?.let { parts.add("鞋子:${ref(it)}") }
            if (o.style.isNotBlank()) parts.add("风格:${o.style}")
            sb.append("[$i] ").append(parts.joinToString(" + ")).append("\n")
        }

        val reply = if (images.isNotEmpty()) {
            client.chatWithImages(scenarioPrompt, sb.toString(), images)
        } else {
            client.chat(scenarioPrompt, sb.toString())
        } ?: return emptyList()

        // 3. 解析 AI 返回 {index, reason} 数组
        return try {
            val cleaned = reply
                .replace(Regex("```[a-zA-Z]*"), "")
                .replace("```", "")
                .trim()
                .let { s ->
                    val start = s.indexOf('[')
                    val end = s.lastIndexOf(']')
                    if (start >= 0 && end > start) s.substring(start, end + 1) else s
                }
            val arr = JSONArray(cleaned)
            val byIndex = candidates.mapIndexed { i, o -> i to o }.toMap()
            val result = mutableListOf<Outfit>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val idx = o.optInt("index", -1)
                val outfit = byIndex[idx] ?: continue
                val reason = o.optString("reason", "").trim()
                if (result.none { it.items.map { x -> x.id }.sorted() == outfit.items.map { x -> x.id }.sorted() }) {
                    result.add(if (reason.isNotBlank()) outfit.copy(reason = reason) else outfit)
                }
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 收集候选搭配涉及的衣物（去重、保序），最多 16 件，避免一次发太多图。
     * 顺序：按候选搭配先后 + 每套内部的角色顺序。
     */
    private fun collectImageItems(candidates: List<Outfit>): List<ClothingItem> {
        val seen = LinkedHashMap<Long, ClothingItem>()
        for (o in candidates) {
            for (it in o.items) {
                if (it.id !in seen && it.photoPath.isNotBlank()) seen[it.id] = it
                if (seen.size >= 16) return seen.values.toList()
            }
        }
        return seen.values.toList()
    }

    /** 构造发给 AI 的用户输入 */
    private fun buildPrompt(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        season: Season?,
        imageIndex: Map<Long, Int>,
        profileText: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append("【当前天气】\n")
        sb.append("城市：${weather.cityName}，天气：${weather.weatherDesc}，")
        sb.append("当前气温 ${weather.temperature.toInt()}℃，体感 ${weather.feelsLike.toInt()}℃，")
        sb.append("今日 ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃，湿度 ${weather.humidity}%，")
        sb.append("降水概率 ${weather.precipProbability}%。\n")
        if (profileText.isNotBlank()) {
            sb.append("【用户个人形象档案】（重排时请结合它：适合的颜色/领型/版型排前面，明显不适合的排后面，并在 reason 里说明「适合你的季型/体型」）\n")
            sb.append(profileText).append("\n\n")
        }
        if (season != null) {
            sb.append("【本次推荐的目标季节】${season.label}：只应推荐适合${season.label}的搭配，明显不属于该季节（如夏季出现羽绒服/毛衣/厚裤）的搭配要判 valid=false。\n\n")
        } else {
            sb.append("【本次推荐模式】今日推荐：按当前实时气温推荐，不锁定季节。\n\n")
        }

        sb.append("【图片与衣物的对应关系】（第1张图=图1，依此类推；请按图片实际样子判断）\n")
        // 按图片序号输出：图1 → 衣物基本信息
        imageIndex.entries.sortedBy { it.value }.forEach { (id, idx) ->
            val item = candidates.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.id == id } ?: return@forEach
            val parts = mutableListOf<String>()
            parts.add(item.category)
            if (item.subtype.isNotBlank()) parts.add(item.subtype)
            parts.add("录入色:${item.color}")
            if (item.thickness != "适中") parts.add("厚薄:${item.thickness}")
            if (item.isWarm) parts.add("保暖")
            if (item.styleTags.isNotBlank()) parts.add("录入风格:${item.styleTags}")
            sb.append("图${idx + 1} = ").append(parts.joinToString("，")).append("\n")
        }
        sb.append("\n")

        sb.append("【候选搭配】共 ${candidates.size} 套（序号从 0 开始，括号里是图号）：\n")
        candidates.forEachIndexed { i, o ->
            val parts = mutableListOf<String>()
            fun ref(it: ClothingItem): String {
                val imgNo = imageIndex[it.id]?.let { n -> "@图${n + 1}" } ?: ""
                return "${it.subtype.ifBlank { it.category }}(${it.color})$imgNo"
            }
            o.inner?.let { parts.add("内搭:${ref(it)}") }
            o.top?.let { parts.add("上装:${ref(it)}") }
            o.vest?.let { parts.add("马甲:${ref(it)}") }
            o.outerwear?.let { parts.add("外套:${ref(it)}") }
            o.bottom?.let { parts.add("下装:${ref(it)}") }
            o.dress?.let { parts.add("连衣裙:${ref(it)}") }
            o.shoes?.let { parts.add("鞋子:${ref(it)}") }
            sb.append("[$i] ").append(parts.joinToString(" + ")).append("\n")
        }
        return sb.toString()
    }

    /** AI 返回解析结果：每套的 index / valid / reason / style / scenes */
    private data class AiOutfitResult(
        val index: Int,
        val valid: Boolean,
        val reason: String,
        val style: String,
        val scenes: List<String>
    )

    /** 解析 AI 返回的 JSON，解析失败返回空列表 */
    private fun parseReply(reply: String): List<AiOutfitResult> {
        return try {
            val cleaned = reply
                .replace(Regex("```[a-zA-Z]*"), "")
                .replace("```", "")
                .trim()
                .let { s ->
                    val start = s.indexOf('[')
                    val end = s.lastIndexOf(']')
                    if (start >= 0 && end > start) s.substring(start, end + 1) else s
                }
            val arr = JSONArray(cleaned)
            val result = mutableListOf<AiOutfitResult>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val idx = o.optInt("index", -1)
                if (idx < 0) continue
                val valid = o.optBoolean("valid", true)
                val reason = o.optString("reason", "").trim()
                // style 兼容两种返回：字符串 "休闲简约" 或数组 ["简约休闲","轻通勤"]
                val style = when (val st = o.opt("style")) {
                    is JSONArray -> (0 until st.length()).map { st.optString(it).trim() }.filter { it.isNotBlank() }.joinToString("·")
                    else -> o.optString("style", "").trim()
                }
                val scenes = mutableListOf<String>()
                val sArr = o.optJSONArray("scenes")
                if (sArr != null) {
                    for (k in 0 until sArr.length()) {
                        val s = sArr.optString(k).trim()
                        if (s.isNotBlank()) scenes.add(s)
                    }
                }
                result.add(AiOutfitResult(idx, valid, reason, style, scenes))
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }
}
