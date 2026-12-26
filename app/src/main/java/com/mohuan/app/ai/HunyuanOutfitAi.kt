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
 * 作用：把衣橱、天气、以及本地规则引擎产出的候选搭配一起发给混元大模型，
 * 让 AI 挑出更合理的搭配组合，并生成更自然的推荐理由，回填到结果里。
 *
 * 容错：AI 调用失败或返回无法解析时，原样返回候选结果，绝不中断推荐主流程。
 */
class HunyuanOutfitAi : OutfitAi {

    private val client = HunyuanClient()

    private val systemPrompt = """
        你是一位审美在线的专业穿搭顾问，负责「校验并优化」用户衣橱的候选搭配。用户会给你：当前天气、衣橱衣物清单、以及若干套候选搭配（每套已列出具体衣物及其角色：内搭/上装/外套/下装/鞋子，含颜色/厚度/风格）。

        你的任务分三步：

        第一步【合理性校验】——逐套检查有没有硬伤，有则 valid=false：
        - 结构残缺：缺少上装或缺少下装（裤子/裙子）
        - 荒谬叠穿：内搭和外层上装是同类厚衣物（如「毛衣+毛衣」「卫衣+卫衣」），或穿了两件厚外套
        - 与天气/季节矛盾：严寒只穿短袖、炎热叠穿羽绒服；「夏季」推荐里出现毛衣/羽绒服/厚裤
        - 明显撞色：饱和互补色硬碰（红+绿、黄+紫、橙+蓝等）

        第二步【审美评分】——按真实时尚审美给合理搭配排序（越靠前越推荐）：
        - 色彩：中性色（黑白灰米卡其）打底+一个点缀色最稳；同色系/邻近色柔和；全身颜色≤3种；
        - 风格统一：运动配运动、通勤配通勤；避免「运动+商务」「街头+正装」这类冲突
        - 厚薄协调：上下装厚薄相近，鞋的风格与整体一致
        - 场合与季节：与指定季节/气温契合

        第三步【挑选与润色】——从合理搭配里挑出最协调的 3~5 套（按推荐度从高到低排序），为每套写一句自然、口语化、有审美理由的推荐（30字内，如「灰+白基础上衣，蓝色牛仔提亮，清爽利落」）。

        严格只输出 JSON 数组，不要任何其他文字。每套候选都要出现（valid 标记合理与否），index 是候选序号从 0 开始：
        [
          {"index": 0, "valid": true,  "reason": "黑白灰打底配牛仔裤，清爽利落"},
          {"index": 1, "valid": false, "reason": ""},
          {"index": 2, "valid": true,  "reason": "米色+卡其同色系，温柔耐看"}
        ]
    """.trimIndent()

    override suspend fun enhance(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        season: Season?
    ): List<Outfit> {
        if (candidates.isEmpty()) return candidates

        val userPrompt = buildPrompt(wardrobe, weather, candidates, season)
        val reply = client.chat(systemPrompt, userPrompt) ?: return candidates

        val parsed = parseReply(reply)
        if (parsed.isEmpty()) return candidates

        // 用 AI 返回结果：过滤掉 valid=false 的不合理搭配；保留的按 AI 顺序重排 + 替换 reason
        val byIndex = candidates.mapIndexed { i, o -> i to o }.toMap()
        val enhanced = mutableListOf<Outfit>()
        for (p in parsed) {
            val idx = p.first
            val valid = p.second
            val reason = p.third
            if (!valid) continue // 过滤不合理搭配
            val outfit = byIndex[idx] ?: continue
            enhanced.add(if (reason.isNotBlank()) outfit.copy(reason = reason) else outfit)
        }
        // 未被 AI 明确判定为不合理的搭配，按原顺序排在后面（保证仍有兜底结果）
        val handledIdx = parsed.map { it.first }.toSet()
        candidates.forEachIndexed { i, o ->
            if (i !in handledIdx) enhanced.add(o)
        }
        return enhanced.ifEmpty { candidates }
    }

    /** 构造发给 AI 的用户输入 */
    private fun buildPrompt(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        season: Season?
    ): String {
        val sb = StringBuilder()
        sb.append("【当前天气】\n")
        sb.append("城市：${weather.cityName}，天气：${weather.weatherDesc}，")
        sb.append("当前气温 ${weather.temperature.toInt()}℃，体感 ${weather.feelsLike.toInt()}℃，")
        sb.append("今日 ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃，湿度 ${weather.humidity}%，")
        sb.append("降水概率 ${weather.precipProbability}%。\n")
        // 明确告诉 AI 本次推荐的目标季节 / 模式，便于校验季节合理性
        if (season != null) {
            sb.append("【本次推荐的目标季节】${season.label}：只应推荐适合${season.label}的搭配，明显不属于该季节（如夏季出现羽绒服/毛衣/厚裤）的搭配要判 valid=false。\n\n")
        } else {
            sb.append("【本次推荐模式】今日推荐：按当前实时气温推荐，不锁定季节。\n\n")
        }

        sb.append("【衣橱衣物】共 ${wardrobe.size} 件：\n")
        wardrobe.forEach { item ->
            val parts = mutableListOf<String>()
            parts.add(item.category)
            if (item.subtype.isNotBlank()) parts.add(item.subtype)
            parts.add(item.color)
            if (item.thickness != "适中") parts.add(item.thickness)
            if (item.isWarm) parts.add("保暖")
            if (item.season.isNotBlank()) parts.add("季节:${item.season}")
            if (item.styleTags.isNotBlank()) parts.add(item.styleTags)
            sb.append("- ").append(parts.joinToString("，")).append("\n")
        }
        sb.append("\n")

        sb.append("【候选搭配】共 ${candidates.size} 套（序号从 0 开始）：\n")
        candidates.forEachIndexed { i, o ->
            val parts = mutableListOf<String>()
            // 明确标注每件衣物的角色，便于 AI 校验「内搭 vs 上装」是否重复
            o.inner?.let { parts.add("内搭:${it.subtype.ifBlank { it.category }}(${it.color})") }
            o.top?.let { parts.add("上装:${it.subtype.ifBlank { it.category }}(${it.color})") }
            o.outerwear?.let { parts.add("外套:${it.subtype.ifBlank { it.category }}(${it.color})") }
            o.bottom?.let { parts.add("下装:${it.subtype.ifBlank { it.category }}(${it.color})") }
            o.dress?.let { parts.add("连衣裙:${it.subtype.ifBlank { it.category }}(${it.color})") }
            o.shoes?.let { parts.add("鞋子:${it.subtype.ifBlank { it.category }}(${it.color})") }
            sb.append("[$i] ").append(parts.joinToString(" + ")).append("\n")
        }
        return sb.toString()
    }

    /** 解析 AI 返回的 JSON，返回 (index, valid, reason) 列表；解析失败返回空列表 */
    private fun parseReply(reply: String): List<Triple<Int, Boolean, String>> {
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
            val result = mutableListOf<Triple<Int, Boolean, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val idx = o.optInt("index", -1)
                val valid = o.optBoolean("valid", true)
                val reason = o.optString("reason", "").trim()
                if (idx >= 0) {
                    result.add(Triple(idx, valid, reason))
                }
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }
}
