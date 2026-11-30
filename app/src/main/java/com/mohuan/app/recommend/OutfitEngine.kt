package com.mohuan.app.recommend

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season
import com.mohuan.app.weather.WeatherInfo
import kotlin.math.abs

/**
 * 穿搭推荐引擎
 *
 * 根据「季节 + 实时天气（温度/天气状况）+ 衣橱已有衣物」推荐整套穿搭。
 * 规则可复算、可解释，不依赖外部 AI。
 */
class OutfitEngine {

    /**
     * 生成穿搭推荐
     *
     * @param wardrobe 衣橱全部衣物
     * @param weather  实时天气
     * @param season   当前季节（可由日期或用户指定）
     */
    fun recommend(wardrobe: List<ClothingItem>, weather: WeatherInfo, season: Season): OutfitRecommendation {
        val tips = mutableListOf<String>()
        val temp = weather.temperature
        val condition = weather.condition

        // 1. 根据温度判断穿衣层级
        val layer = Layer.fromTemperature(temp)
        tips.add("当前气温 ${temp.toInt()}℃（体感 ${weather.feelsLike.toInt()}℃），建议${layer.description}。")

        // 2. 按季节筛选可穿衣物
        val available = wardrobe.filter { item ->
            val s = Season.fromLabel(item.season) ?: Season.ALL_SEASON
            s == Season.ALL_SEASON || s == season || isAdjacentSeason(s, season)
        }

        if (available.isEmpty()) {
            return OutfitRecommendation(emptyList(), tips, weatherSummary(weather))
        }

        // 3. 按类别分组
        val tops = available.filter { it.category == ClothingCategory.TOP.label }
        val outerwear = available.filter { it.category == ClothingCategory.OUTERWEAR.label }
        val bottoms = available.filter { it.category == ClothingCategory.BOTTOM.label }
        val dresses = available.filter { it.category == ClothingCategory.DRESS.label }
        val shoes = available.filter { it.category == ClothingCategory.SHOES.label }
        val accessories = available.filter { it.category == ClothingCategory.ACCESSORY.label }

        // 4. 天气特判
        if (condition.isRainy) {
            tips.add("有降雨（降水概率 ${weather.precipProbability}%），建议优先选防水/易干的鞋与外套，并备伞。")
        }
        if (condition.isSnowy) {
            tips.add("有降雪，建议保暖外套 + 防滑鞋。")
        }
        if (temp < 5) tips.add("天气寒冷，务必叠穿保暖，外套选羽绒服/棉服。")
        if (temp > 28) tips.add("天气炎热，选轻薄透气面料，注意防晒。")

        // 5. 组装穿搭组合
        val outfits = buildOutfits(layer, tops, outerwear, bottoms, dresses, shoes, accessories, condition, temp)

        // 6. 若衣物不足，给出提示
        if (outfits.isEmpty()) {
            tips.add("衣橱中缺少可搭配的衣物，可在「衣橱缺口」里查看缺什么。")
        }

        return OutfitRecommendation(outfits, tips, weatherSummary(weather))
    }

    private fun buildOutfits(
        layer: Layer,
        tops: List<ClothingItem>,
        outerwear: List<ClothingItem>,
        bottoms: List<ClothingItem>,
        dresses: List<ClothingItem>,
        shoes: List<ClothingItem>,
        accessories: List<ClothingItem>,
        condition: com.mohuan.app.weather.WeatherCondition,
        temp: Double
    ): List<Outfit> {
        val result = mutableListOf<Outfit>()

        // 连衣裙方案（若有）
        if (layer.needDress && dresses.isNotEmpty()) {
            val dress = pick(dresses, temp)
            val shoe = pickShoes(shoes, condition, temp)
            val out = pick(outerwear, temp)
            result.add(
                Outfit(
                    name = "裙装方案",
                    top = null, outerwear = out, bottom = null, dress = dress,
                    shoes = shoe, accessory = pick(accessories, temp),
                    reason = layer.reason,
                    tags = listOf("连衣裙", "优雅")
                )
            )
        }

        // 上装 + 下装方案
        if (tops.isNotEmpty() && bottoms.isNotEmpty()) {
            for (i in 0 until minOf(2, tops.size)) {
                val top = tops[i]
                val bottom = pick(bottoms, temp)
                val out = pick(outerwear, temp)
                val shoe = pickShoes(shoes, condition, temp)
                result.add(
                    Outfit(
                        name = if (i == 0) "通勤方案" else "休闲方案",
                        top = top, outerwear = out, bottom = bottom, dress = null,
                        shoes = shoe, accessory = pick(accessories, temp),
                        reason = layer.reason,
                        tags = buildTags(top, bottom)
                    )
                )
            }
        }

        // 叠穿方案（寒冷时，上装 + 外套 + 下装）
        if (layer.needLayering && outerwear.isNotEmpty() && tops.isNotEmpty() && bottoms.isNotEmpty()) {
            val warmOuter = outerwear.firstOrNull { it.isWarm } ?: outerwear.first()
            result.add(
                Outfit(
                    name = "保暖叠穿方案",
                    top = tops.first(),
                    outerwear = warmOuter,
                    bottom = pick(bottoms, temp),
                    dress = null,
                    shoes = pickShoes(shoes, condition, temp),
                    accessory = accessories.firstOrNull(),
                    reason = "气温较低，${warmOuter.note.ifBlank { "外套" }}保暖，内搭${tops.first().note.ifBlank { "上衣" }}叠穿",
                    tags = listOf("保暖", "叠穿")
                )
            )
        }

        return result.distinctBy { it.items.map { c -> c.id }.sorted() }
    }

    private fun pick(list: List<ClothingItem>, temp: Double): ClothingItem? {
        if (list.isEmpty()) return null
        // 温度高优先选薄的，温度低优先选厚的
        val sorted = list.sortedBy { item ->
            when (item.thickness) {
                "薄" -> if (temp > 20) 0 else 2
                "厚" -> if (temp < 10) 0 else 2
                else -> 1
            }
        }
        return sorted.firstOrNull()
    }

    private fun pickShoes(list: List<ClothingItem>, condition: com.mohuan.app.weather.WeatherCondition, temp: Double): ClothingItem? {
        if (list.isEmpty()) return null
        if (condition.isRainy || condition.isSnowy) {
            list.firstOrNull { it.isWaterproof }?.let { return it }
        }
        return pick(list, temp)
    }

    private fun buildTags(top: ClothingItem, bottom: ClothingItem?): List<String> {
        val tags = mutableListOf<String>()
        val topColor = ClothingColor.fromLabel(top.color)
        val bottomColor = bottom?.let { ClothingColor.fromLabel(it.color) }
        if (topColor != null && bottomColor != null) {
            tags.add("${topColor.label}+${bottomColor.label}")
        }
        top.styleTags.split(",").map { it.trim() }.filter { it.isNotBlank() }
            .forEach { tags.add(it) }
        return tags.distinct()
    }

    private fun weatherSummary(weather: WeatherInfo): String =
        "${weather.cityName} ${weather.weatherDesc} ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃，" +
            "当前 ${weather.temperature.toInt()}℃，湿度 ${weather.humidity}%"

    private fun isAdjacentSeason(s: Season, current: Season): Boolean {
        // 季节相邻过渡期也可穿（如初秋穿夏末的衣物）
        val order = listOf(Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER)
        val i = order.indexOf(s)
        val j = order.indexOf(current)
        if (i < 0 || j < 0) return false
        return abs(i - j) <= 1 || (i == 0 && j == 3) || (i == 3 && j == 0)
    }

    /**
     * 穿衣层级
     */
    enum class Layer(val description: String, val reason: String, val needLayering: Boolean, val needDress: Boolean) {
        HOT("清凉轻薄，短袖短裤即可", "天气炎热，选轻薄透气", false, true),
        WARM("单件上衣 + 长裤/裙装", "温度舒适，单层即可", false, true),
        COOL("加一件薄外套或针织", "稍凉，需加外套", false, true),
        COLD("厚外套或毛衣，注意保暖", "偏冷，需厚外套", true, false),
        VERY_COLD("羽绒服/棉服 + 叠穿保暖", "严寒，需羽绒服叠穿", true, false);

        companion object {
            fun fromTemperature(temp: Double): Layer = when {
                temp >= 28 -> HOT
                temp >= 20 -> WARM
                temp >= 12 -> COOL
                temp >= 5 -> COLD
                else -> VERY_COLD
            }
        }
    }
}
