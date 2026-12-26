package com.mohuan.app.ai

import com.mohuan.app.data.ClothingItem
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.recommend.OutfitAi
import com.mohuan.app.weather.WeatherInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * 混元 AI 搭配增强器：实现 [OutfitAi] 接口。
 *
 * 作用：把衣橱、天气、以及本地规则引擎产出的候选搭配一起发给混元大模型，
 * 让 AI 挑出更合理的搭配组合，并生成更自然的推荐理由，回填到结果里。
 *
 * 容错：AI 调用失败或返回无法解析时，原样返回候选结果，绝不中断推荐主流程。
 */
class HunyuanOutfitAi : OutfitAi {

    private val client = HunyuanClient()

    private val systemPrompt = """
        你是一位专业的穿搭顾问。用户会给你：当前天气情况、他的衣橱衣物清单、以及若干套「候选搭配」。
        请你从中挑选出最合适、最协调的 3~5 套搭配，并为每套写一句自然、口语化的推荐理由。

        要求：
        1. 必须保证每套搭配结构完整：有上衣，有下装（裤子或裙子），寒冷天气时上衣里要有内搭、外面可加外套。
        2. 优先考虑颜色协调、风格一致、厚薄与气温匹配。
        3. 推荐理由要通俗自然，不要出现专业术语，控制在 30 字以内。
        4. 严格输出 JSON，不要输出任何其他文字。格式如下（index 对应候选搭配里的序号，从 0 开始）：
        [
          {"index": 0, "reason": "这套颜色清爽，适合今天的气温"},
          {"index": 2, "reason": "毛衣叠穿保暖又好看"}
        ]
    """.trimIndent()

    override suspend fun enhance(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>
    ): List<Outfit> {
        if (candidates.isEmpty()) return candidates

        val userPrompt = buildPrompt(wardrobe, weather, candidates)
        val reply = client.chat(systemPrompt, userPrompt) ?: return candidates

        val parsed = parseReply(reply)
        if (parsed.isEmpty()) return candidates

        // 用 AI 返回的 index 顺序重排 + 替换 reason
        val byIndex = candidates.mapIndexed { i, o -> i to o }.toMap()
        val enhanced = mutableListOf<Outfit>()
        for (p in parsed) {
            val idx = p.first
            val reason = p.second
            val outfit = byIndex[idx] ?: continue
            enhanced.add(outfit.copy(reason = reason))
        }
        // 未被 AI 选中的搭配，按原顺序排在后面（保证仍有兜底结果）
        val selectedIdx = parsed.map { it.first }.toSet()
        candidates.forEachIndexed { i, o ->
            if (i !in selectedIdx) enhanced.add(o)
        }
        return enhanced.ifEmpty { candidates }
    }

    /** 构造发给 AI 的用户输入 */
    private fun buildPrompt(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>
    ): String {
        val sb = StringBuilder()
        sb.append("【当前天气】\n")
        sb.append("城市：${weather.cityName}，天气：${weather.weatherDesc}，")
        sb.append("当前气温 ${weather.temperature.toInt()}℃，体感 ${weather.feelsLike.toInt()}℃，")
        sb.append("今日 ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃，湿度 ${weather.humidity}%，")
        sb.append("降水概率 ${weather.precipProbability}%。\n\n")

        sb.append("【衣橱衣物】共 ${wardrobe.size} 件：\n")
        wardrobe.forEach { item ->
            val parts = mutableListOf<String>()
            parts.add(item.category)
            if (item.subtype.isNotBlank()) parts.add(item.subtype)
            parts.add(item.color)
            if (item.thickness != "适中") parts.add(item.thickness)
            if (item.isWarm) parts.add("保暖")
            if (item.styleTags.isNotBlank()) parts.add(item.styleTags)
            sb.append("- ").append(parts.joinToString("，")).append("\n")
        }
        sb.append("\n")

        sb.append("【候选搭配】共 ${candidates.size} 套（序号从 0 开始）：\n")
        candidates.forEachIndexed { i, o ->
            val itemsDesc = o.items.map { c ->
                (if (c.subtype.isNotBlank()) c.subtype else c.category) + "(" + c.color + ")"
            }.joinToString(" + ")
            sb.append("[$i] ").append(itemsDesc).append("\n")
        }
        return sb.toString()
    }

    /** 解析 AI 返回的 JSON，返回 (index, reason) 列表；解析失败返回空列表 */
    private fun parseReply(reply: String): List<Pair<Int, String>> {
        return try {
            // 去掉可能的 markdown 代码块包裹（```json ... ```），只取中间纯 JSON 部分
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
            val result = mutableListOf<Pair<Int, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val idx = o.optInt("index", -1)
                val reason = o.optString("reason", "").trim()
                if (idx >= 0 && reason.isNotEmpty()) {
                    result.add(idx to reason)
                }
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }
}
