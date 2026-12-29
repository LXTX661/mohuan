package com.mohuan.app.travel

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingSubtype
import com.mohuan.app.recommend.Layering
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.recommend.OutfitEngine
import com.mohuan.app.weather.WeatherCondition
import com.mohuan.app.weather.WeatherInfo
import kotlin.random.Random

/** 出行期间某一天的天气摘要（用户输入的时间段内逐日） */
data class TravelDay(
    val date: String,          // 2026-12-30
    val tempMin: Double,
    val tempMax: Double,
    val weatherCode: Int,
    val precipProb: Int
) {
    val condition: WeatherCondition get() = WeatherCondition.fromCode(weatherCode)
    val isRainy: Boolean get() = condition.isRainy
    val isSnowy: Boolean get() = condition.isSnowy
}

/** 一项「特别推荐」：目的地天气需要、但衣橱里没有的东西（雨伞/防晒等） */
data class TravelExtra(val name: String, val reason: String)

/**
 * 出行规划结果：
 * - tripSummary 行程概要（城市、日期、天气）
 * - packingList 携带清单（按类别，贴合行李箱容量）
 * - outfits 抵达后每天的推荐搭配（可刷新换一批）
 * - specialItems 特别推荐（目的地需要但衣橱没有，如雨伞、防晒霜、暖宝宝）
 */
data class TravelPlan(
    val city: String,
    val startDate: String,
    val endDate: String,
    val days: Int,
    val days_weather: List<TravelDay>,
    val avgMin: Double,
    val avgMax: Double,
    val hasRain: Boolean,
    val hasSnow: Boolean,
    val hasHeat: Boolean,
    val hasCold: Boolean,
    val packingList: List<PackCategory>,
    val outfits: List<Outfit>,
    val specialItems: List<TravelExtra>,
    val tips: List<String>
)

/** 携带清单的一类（如「上装」+ 需要带几件） */
data class PackCategory(
    val category: String,
    val requiredCount: Int,
    val items: List<PackedItem>,
    val note: String = ""
)

data class PackedItem(
    val item: ClothingItem,
    val reason: String = "",
    /** 是否由用户手动指定必带（「我想带的衣服」） */
    val userPicked: Boolean = false
)

enum class TripPref(val label: String) {
    GENERAL("通用"),
    BUSINESS("商务出差"),
    LEISURE("休闲旅游"),
    OUTDOOR("户外徒步")
}

/**
 * 出行规划引擎（纯本地规则，快速、离线可用）。
 *
 * 核心逻辑：
 * 1. 根据「出行时间段 + 目的地逐日天气」计算：要带几套衣服才够穿（行李箱容量限制）。
 * 2. 每天一套主搭配，N 天出行按 min(N, 4) 套计算；用「上衣 / 鞋子」做搭配变化，
 *    下装尽量少带（1~2 条）。
 * 3. 雨天 → 带防水鞋/外套，衣橱没有雨伞等 → 出「特别推荐」。
 * 4. 高温 → 防晒霜/遮阳帽；低温 → 暖宝宝/手套；出差 → 正装/电脑包。
 */
class TravelPlanner {

    private val engine = OutfitEngine()

    /** 内置的常见出行必备品关键词（用于判断衣橱里有没有） */
    private val extraKeywords = mapOf(
        "雨伞" to listOf("雨伞", "伞"),
        "防晒霜" to listOf("防晒霜", "防晒"),
        "遮阳帽" to listOf("遮阳帽", "帽子", "帽"),
        "太阳镜" to listOf("太阳镜", "墨镜"),
        "暖宝宝" to listOf("暖宝宝", "手套", "围巾"),
        "保温杯" to listOf("保温杯", "水杯"),
        "充电宝" to listOf("充电宝", "移动电源"),
        "转换插头" to listOf("转换插头", "插头")
    )

    /**
     * 生成出行规划。
     *
     * @param city        目的地城市名
     * @param startDate   出发日期 yyyy-MM-dd
     * @param endDate     返程日期 yyyy-MM-dd
     * @param wardrobe    衣橱衣物
     * @param daysWeather 目的地出行期间的逐日天气
     * @param pref        出行偏好（通用/商务/休闲/户外）
     * @param shuffle     是否「换一批」（打乱搭配与单品顺序）
     */
    fun plan(
        city: String,
        startDate: String,
        endDate: String,
        wardrobe: List<ClothingItem>,
        daysWeather: List<TravelDay>,
        pref: TripPref = TripPref.GENERAL,
        shuffle: Boolean = false,
        /** 用户指定「我想带」的衣服 id（必带；其余按携带总量补足） */
        selectedItemIds: List<Long> = emptyList(),
        /** 「回避」的衣物 id：本次规划不使用（也不参与自动补件） */
        avoidedIds: List<Long> = emptyList()
    ): TravelPlan {
        val tips = mutableListOf<String>()
        val days = (daysWeather.size).coerceAtLeast(1)
        val days_weather = daysWeather.ifEmpty {
            // 天气取不到时，用今天作为兜底
            listOf(TravelDay(startDate, 0.0, 0.0, 0, 0))
        }

        // 1. 计算出行期间的温度范围与异常天气
        val hasWeather = daysWeather.isNotEmpty()
        val avgMin = if (hasWeather) daysWeather.minOf { it.tempMin } else 18.0
        val avgMax = if (hasWeather) daysWeather.maxOf { it.tempMax } else 26.0
        val hasRain = daysWeather.any { it.isRainy || it.precipProb >= 40 }
        val hasSnow = daysWeather.any { it.isSnowy }
        val hasHeat = avgMax >= 28.0
        val hasCold = avgMin <= 5.0
        val mid = (avgMin + avgMax) / 2.0
        val minTemp = avgMin
        val maxTemp = avgMax

        tips.add("📍 $city · $startDate ~ $endDate（共 $days 天）")
        if (hasWeather) {
            tips.add("🌡 行程期间气温 ${minTemp.toInt()}~${maxTemp.toInt()}℃，${weatherTrendLabel(hasRain, hasSnow, hasHeat, hasCold)}")
        } else {
            tips.add("⚠️ 暂时取不到目的地这段时间的天气预报，先按默认 18~26℃ 规划，出发前请再看一次天气。")
        }

        // 2. 过滤掉「暂不推荐」与「回避」的衣物
        val avoidSet = avoidedIds.toSet()
        val eligible = wardrobe.filter { !it.excluded && it.id !in avoidSet }
        // 用户手动指定「我想带」的衣物（优先占用携带名额）
        val mustBring = wardrobe.filter { it.id in selectedItemIds.toSet() && it.id !in avoidSet && !it.excluded }
        if (eligible.isEmpty()) {
            tips.add("衣橱还是空的，先在「衣橱」里添加衣物再规划出行。")
            return TravelPlan(
                city = city, startDate = startDate, endDate = endDate, days = days,
                days_weather = days_weather, avgMin = minTemp, avgMax = maxTemp,
                hasRain = hasRain, hasSnow = hasSnow, hasHeat = hasHeat, hasCold = hasCold,
                packingList = emptyList(), outfits = emptyList(),
                specialItems = emptyList(), tips = tips
            )
        }

        // 3. 按天数算要带多少件（行李箱容量）
        val n = days.coerceAtMost(30)
        val outfitNeed = when {
            n <= 2 -> 1
            n <= 4 -> 2
            n <= 7 -> 3
            else -> 4
        }
        val topNeed = outfitNeed + (if (n >= 4) 1 else 0)   // 上衣可以换着穿
        val bottomNeed = when {
            n <= 2 -> 1
            n <= 6 -> 2
            else -> 2
        }
        val shoeNeed = if (n >= 5 && hasRain) 2 else 1

        // 4. 选携带单品
        val tops = eligible.filter { it.category == ClothingCategory.TOP.label && !Layering.isVest(it) }
        val vests = eligible.filter { Layering.isVest(it) }
        val outerwear = eligible.filter { it.category == ClothingCategory.OUTERWEAR.label }
        val bottoms = eligible.filter { it.category == ClothingCategory.BOTTOM.label }
        val dresses = eligible.filter { it.category == ClothingCategory.DRESS.label }
        val shoes = eligible.filter { it.category == ClothingCategory.SHOES.label }
        val accessories = eligible.filter { it.category == ClothingCategory.ACCESSORY.label }

        // 单品打分：更贴合行程温度的优先
        fun fitScore(item: ClothingItem): Int {
            var s = 0
            val rank = when (item.thickness) {
                "薄" -> 1; "适中" -> 2; "厚" -> 3; "加厚" -> 4; else -> 2
            }
            s += when {
                mid >= 26 -> if (rank <= 2) 3 else -2
                mid >= 18 -> if (rank == 2) 3 else if (rank == 1) 2 else 0
                mid >= 10 -> if (rank == 2 || rank == 3) 3 else 0
                mid >= 3 -> if (rank >= 3) 3 else 0
                else -> if (rank >= 4) 3 else 0
            }
            if (hasRain && item.isWaterproof) s += 3
            if (item.isWarm && mid >= 20) s -= 2
            // 出行偏好风格加分
            val styles = item.styleTags.split(",").map { it.trim() }.filter { it.isNotBlank() }
            when (pref) {
                TripPref.BUSINESS -> if (styles.any { it in listOf("通勤", "商务", "正式", "简约", "干练") }) s += 2
                TripPref.LEISURE -> if (styles.any { it in listOf("休闲", "度假", "甜美", "时尚", "简约") }) s += 2
                TripPref.OUTDOOR -> if (styles.any { it in listOf("运动", "户外", "休闲") }) s += 2
                else -> {}
            }
            // 尽量少带：按颜色/款式多样性轮换
            return s
        }

        val rnd = Random(System.currentTimeMillis())
        /**
         * 从候选里挑 count 件。用户手动指定的必带件（mustBring）直接占名额，
         * 剩余名额按 fitScore 自动补足；shuffle 时在分数相近的前 60% 里打乱。
         */
        fun pick(cands: List<ClothingItem>, count: Int): List<ClothingItem> {
            if (count <= 0) return emptyList()
            val candIds = cands.map { it.id }.toSet()
            val musts = mustBring.filter { it.id in candIds }
            val result = mutableListOf<ClothingItem>()
            result.addAll(musts.take(count))
            if (cands.isEmpty()) return result
            val remaining = count - result.size
            if (remaining <= 0) return result
            val scored = cands.filter { it.id !in result.map { c -> c.id } }.sortedByDescending { fitScore(it) }
            val pool = if (shuffle) {
                // 换一批：在分数相近的前 60% 里随机打乱
                val head = scored.take(maxOf(remaining + 1, (scored.size * 0.6).toInt().coerceAtLeast(remaining)))
                head.shuffled(rnd)
            } else scored
            // 简单去重：同类色系只取一个（尽量不同颜色，方便搭配）；用户必带色不参与去重
            val usedColors = result.map { it.color }.toMutableSet()
            for (c in pool) {
                if (result.size >= count) break
                if (c.color !in usedColors || result.isEmpty() || usedColors.size >= 2) {
                    result.add(c)
                    usedColors.add(c.color)
                }
            }
            for (c in pool) {
                if (result.size >= count) break
                if (c.id !in result.map { it.id }) result.add(c)
            }
            return result.take(count)
        }

        val pickTops = pick(tops, topNeed)
        val pickBottoms = pick(bottoms, bottomNeed)
        val pickShoes = pick(shoes.filter { shoesTempOk(it, minTemp, maxTemp) }, shoeNeed)
            .ifEmpty { pick(shoes, shoeNeed) }
        val pickOuter = pick(
            outerwear.filter { outerFit(it, maxTemp, minTemp) },
            if (minTemp < 18) 1 else 0
        )
        val pickVest = pick(vests, if (minTemp < 10 && hasWeather) 1 else 0)
        val pickDress = pick(dresses, if (maxTemp >= 20 && hasWeather) 1 else 0)
        // 用户指定要带、但不在任何品类名额内的（如类别异常）也强制带上，保证「我想带」不被丢掉
        val pickedAllIds = (pickTops + pickBottoms + pickShoes + pickOuter + pickVest + pickDress).map { it.id }.toSet()
        val leftoverMusts = mustBring.filter { it.id !in pickedAllIds }
        val mustIds = mustBring.map { it.id }.toSet()

        // 5. 组装携带清单（带件数说明）
        val packing = mutableListOf<PackCategory>()
        fun toPacked(item: ClothingItem): PackedItem =
            PackedItem(item, reason = if (item.id in mustIds) "你指定要带的" else packReason(item, 1, n), userPicked = item.id in mustIds)

        if (pickTops.isNotEmpty()) {
            packing.add(
                PackCategory(
                    category = "上装",
                    requiredCount = pickTops.size,
                    items = pickTops.map { toPacked(it) },
                    note = "每天换一件，需换洗时多带 1 件"
                )
            )
        }
        if (pickDress.isNotEmpty()) {
            packing.add(PackCategory("连衣裙", pickDress.size, pickDress.map { toPacked(it) }, "穿着拍照，不占地方"))
        }
        if (pickVest.isNotEmpty()) {
            packing.add(PackCategory("马甲/中间层", pickVest.size, pickVest.map { toPacked(it) }, "早晚温差大时叠穿"))
        }
        if (pickOuter.isNotEmpty()) {
            packing.add(PackCategory("外套", pickOuter.size, pickOuter.map { toPacked(it) }, "早晚/室内外温差、车上冷气时穿"))
        }
        if (pickBottoms.isNotEmpty()) {
            packing.add(PackCategory("下装", pickBottoms.size, pickBottoms.map { toPacked(it) }, "下装尽量少带，1~2 条足够"))
        }
        if (pickShoes.isNotEmpty()) {
            packing.add(PackCategory("鞋子", pickShoes.size, pickShoes.map { toPacked(it) }, if (hasRain) "雨天选防水鞋" else "一双舒适好走的鞋"))
        }
        // 配饰：雨天伞/帽，冷天围巾手套（也是必带件优先）
        val accAuto = accessories.filter { accFit(it, hasRain, hasHeat, minTemp) && it.id !in mustIds }.take(2)
        val accPicked = (accessories.filter { it.id in mustIds } + accAuto).distinctBy { it.id }
        if (accPicked.isNotEmpty()) {
            packing.add(PackCategory("配饰", accPicked.size, accPicked.map { toPacked(it) }))
        }
        // 品类异常但用户指定要带的：兜底单独列一组「其他」
        if (leftoverMusts.isNotEmpty()) {
            packing.add(PackCategory("其他", leftoverMusts.size, leftoverMusts.map { toPacked(it) }, "你指定要带的"))
        }

        // 6. 生成推荐搭配（用「行程平均天气」为条件跑本地推荐引擎）
        //    只要有用户指定的必带件，就补一套「围绕所选衣服」的搭配（不要求所有推荐都围绕它）
        val planWeather = WeatherInfo(
            cityName = city,
            temperature = mid,
            feelsLike = mid,
            tempMin = minTemp,
            tempMax = maxTemp,
            humidity = if (hasRain) 80 else 55,
            weatherCode = if (hasSnow) 71 else if (hasRain) 61 else 0,
            weatherDesc = if (hasSnow) "有雪" else if (hasRain) "有雨" else "晴到多云",
            precipProbability = if (hasRain) 70 else 10
        )
        val allRecommended = engine.recommendToday(eligible, planWeather, shuffle = shuffle).outfits
        val packedIds = (pickTops + pickBottoms + pickShoes + pickOuter + pickVest + pickDress + accPicked)
            .map { it.id }.toSet()
        // 优先用「这次携带的单品」拼出的搭配
        var outfits = allRecommended
            .map { o -> o to (o.items.count { it.id in packedIds }) }
            .filter { it.second >= minOf(2, it.first.items.size) }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(maxOf(outfitNeed + 1, 3))
        if (outfits.isEmpty()) outfits = allRecommended.take(3)

        // 用户指定「想带」的衣服：围绕其中每件（最多取前 4 件）补一套搭配，放在结果前面
        if (mustBring.isNotEmpty()) {
            val anchorOutfits = mutableListOf<Outfit>()
            mustBring.take(4).forEach { anchor ->
                val r = engine.recommendForItem(anchor, eligible, planWeather, shuffle = shuffle)
                val best = r.outfits.firstOrNull()
                if (best != null) anchorOutfits.add(best)
            }
            // 去重：与已有搭配重复的跳过
            val existingKeys = outfits.map { o -> o.items.map { it.id }.sorted() }.toSet()
            val fresh = anchorOutfits.filter { o -> o.items.map { it.id }.sorted() !in existingKeys }
            outfits = (fresh + outfits).distinctBy { o -> o.items.map { it.id }.sorted() }
            tips.add("✨ 已围绕你指定要带的 ${mustBring.size} 件衣物优先搭配，并补足其余携带单品。")
        }

        // 7. 特别推荐：衣橱没有但目的地天气需要的物品
        val special = mutableListOf<TravelExtra>()
        val allText = eligible.joinToString(" ") {
            "${it.subtype} ${it.category} ${it.note} ${it.color} ${it.styleTags}"
        }
        fun hasInWardrobe(keyword: String): Boolean =
            extraKeywords[keyword]?.any { allText.contains(it) } == true

        if (hasRain) {
            if (!hasInWardrobe("雨伞")) special.add(TravelExtra("雨伞 / 雨衣", "行程期间有雨，衣橱里没有雨伞，建议带一把折叠伞或雨衣"))
        }
        if (hasHeat) {
            if (!hasInWardrobe("防晒霜")) special.add(TravelExtra("防晒霜", "最高 ${maxTemp.toInt()}℃，户外时间长注意防晒"))
            if (!hasInWardrobe("太阳镜")) special.add(TravelExtra("太阳镜 / 墨镜", "晴天紫外线强，保护眼睛"))
        }
        if (minTemp <= 8) {
            if (!hasInWardrobe("暖宝宝")) special.add(TravelExtra("暖宝宝 / 手套围巾", "最低 ${minTemp.toInt()}℃，早晚很冷，备一副手套或暖宝宝"))
        }
        if (hasSnow) special.add(TravelExtra("防滑鞋 / 冰爪", "有降雪，路面湿滑注意防滑"))
        // 充电宝/转换头属于常备：只放一条合并提示（不强制）
        special.add(TravelExtra("充电宝 / 充电器", "出行常备，手机导航拍照很费电"))

        // 出差偏好补充
        if (pref == TripPref.BUSINESS) {
            val hasFormal = eligible.any {
                it.category == ClothingCategory.OUTERWEAR.label &&
                    (it.subtype == ClothingSubtype.BLAZER.label || it.subtype == ClothingSubtype.WOOL_COAT.label)
            }
            if (!hasFormal) special.add(TravelExtra("西装外套 / 正装", "出差商务场合，衣橱里没有正装外套，建议备一件"))
        }

        // 8. 通用提示
        tips.add("🧳 已按 $n 天出行量规划：上装 ${pickTops.size} 件、下装 ${pickBottoms.size} 件、鞋 ${pickShoes.size} 双，装在 20 寸登机箱刚好。")
        if (n >= 5) tips.add("💡 超过 4 天的行程建议在酒店中途洗一次衣服，能少带一半行李。")
        if (hasRain) tips.add("☔ 行程中有雨，已优先选防水鞋/外套。")
        if (hasHeat) tips.add("☀️ 天气炎热，建议带轻薄透气衣物，注意防晒补水。")
        if (minTemp <= 5) tips.add("❄️ 气温很低，务必带保暖外套和叠穿内搭。")

        return TravelPlan(
            city = city, startDate = startDate, endDate = endDate, days = days,
            days_weather = days_weather, avgMin = minTemp, avgMax = maxTemp,
            hasRain = hasRain, hasSnow = hasSnow, hasHeat = hasHeat, hasCold = hasCold,
            packingList = packing, outfits = outfits, specialItems = special, tips = tips
        )
    }

    private fun packReason(item: ClothingItem, count: Int, days: Int): String =
        "带 $count 件，${days} 天够换洗"

    private fun outerFit(item: ClothingItem, maxTemp: Double, minTemp: Double): Boolean {
        // 最低温 < 18 才带外套；高温地区不带厚外套
        if (minTemp >= 18) return false
        return if (maxTemp >= 28) false else true
    }

    private fun shoesTempOk(shoe: ClothingItem, minTemp: Double, maxTemp: Double): Boolean {
        val sub = shoe.subtype
        val rank = shoeStateRank(shoe)
        // 冷天不要凉鞋/拖鞋；热天不要厚靴
        if (minTemp <= 8 && rank <= 1) return false
        if (maxTemp >= 28 && sub.contains("靴")) return false
        return true
    }

    private fun shoeStateRank(shoe: ClothingItem): Int = when {
        shoe.subtype.contains("凉鞋") || shoe.subtype.contains("拖鞋") -> 1
        shoe.subtype.contains("运动鞋") || shoe.subtype.contains("休闲鞋") -> 2
        shoe.subtype.contains("皮鞋") -> 2
        shoe.subtype.contains("靴") -> 3
        else -> 2
    }

    private fun accFit(item: ClothingItem, hasRain: Boolean, hasHeat: Boolean, minTemp: Double): Boolean {
        val t = "${item.subtype} ${item.category} ${item.note}"
        if (hasRain && (t.contains("伞"))) return true
        if (hasHeat && (t.contains("帽") || t.contains("墨镜") || t.contains("太阳镜"))) return true
        if (minTemp <= 8 && (t.contains("围巾") || t.contains("手套") || t.contains("帽"))) return true
        return false
    }

    private fun weatherTrendLabel(hasRain: Boolean, hasSnow: Boolean, hasHeat: Boolean, hasCold: Boolean): String {
        val parts = mutableListOf<String>()
        if (hasSnow) parts.add("有降雪")
        if (hasRain) parts.add("有降雨")
        if (hasHeat) parts.add("白天偏热")
        if (hasCold) parts.add("早晚偏冷")
        if (parts.isEmpty()) parts.add("总体适宜出行")
        return parts.joinToString("，")
    }
}
