package com.mohuan.app.recommend

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingSubtype
import com.mohuan.app.data.Season
import com.mohuan.app.weather.WeatherCondition
import com.mohuan.app.weather.WeatherInfo

/**
 * 穿搭推荐引擎
 *
 * 核心思路：
 * 1. 按「当前季节 + 实时气温」筛选可穿衣物（季节支持多选值）。
 * 2. 结构上保证完整：上装 + 下装 + 鞋子为必需；寒冷时加外套 + 内搭（叠穿）。
 * 3. 用颜色协调 + 厚薄匹配 + 风格一致打分，选出协调度更高的组合。
 * 4. 生成多套搭配，按评分排序。
 *
 * AI 增强：预留 [OutfitAi] 接口，接入后可用大模型对打分结果做二次润色/重排。
 */
class OutfitEngine {

    /** 可选的 AI 增强器（未接入时为 null，走纯规则） */
    var ai: OutfitAi? = null

    /**
     * 生成穿搭推荐
     *
     * @param wardrobe 衣橱全部衣物
     * @param weather  实时天气
     * @param season   目标季节（「今日推荐」时传当前季节，但仍按实时温度决定层级）
     */
    fun recommend(wardrobe: List<ClothingItem>, weather: WeatherInfo, season: Season, shuffle: Boolean = false): OutfitRecommendation {
        return recommendInternal(wardrobe, weather, season, todayMode = false, shuffle = shuffle)
    }

    /**
     * 「今日推荐」：按当前实时气温，不锁定季节，把衣橱里适合当前温度的所有衣物都纳入搭配。
     */
    fun recommendToday(wardrobe: List<ClothingItem>, weather: WeatherInfo, shuffle: Boolean = false): OutfitRecommendation {
        return recommendInternal(wardrobe, weather, Season.ALL_SEASON, todayMode = true, shuffle = shuffle)
    }

    private fun recommendInternal(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        season: Season,
        todayMode: Boolean,
        shuffle: Boolean = false
    ): OutfitRecommendation {
        val tips = mutableListOf<String>()
        val temp = weather.temperature
        val condition = weather.condition

        // 1. 根据温度判断穿衣层级
        val layer = Layer.fromTemperature(temp)
        tips.add("当前气温 ${temp.toInt()}℃（体感 ${weather.feelsLike.toInt()}℃），建议${layer.description}。")

        // 2. 筛选可穿衣物：
        //    - 今日推荐模式：主要按气温/厚薄匹配，季节放宽（全部纳入）
        //    - 普通模式：按季节（含多选）+ 相邻季节过渡筛选
        val available = wardrobe.filter { item ->
            if (todayMode) {
                true // 今日推荐：全部纳入，靠 tempFit 打分排序
            } else {
                Season.matchesWithAdjacent(item.season, season)
            }
        }

        if (available.isEmpty()) {
            return OutfitRecommendation(emptyList(), tips, weatherSummary(weather))
        }

        // 3. 按类别分组（细分类型通过 subtype 判断内搭/外套等）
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
        if (temp < 5) tips.add("天气寒冷，务必叠穿保暖，内搭打底 + 厚外套。")
        if (temp > 28) tips.add("天气炎热，选轻薄透气面料，注意防晒。")

        // 5. 组装穿搭组合
        val outfits = buildOutfits(layer, tops, outerwear, bottoms, dresses, shoes, accessories, condition, temp, shuffle)
            .sortedByDescending { it.score }

        // 6. 若衣物不足，给出提示
        if (outfits.isEmpty()) {
            tips.add("衣橱中缺少可搭配的衣物，可在「衣橱缺口」里查看缺什么。")
        } else {
            tips.add("已按搭配协调度排序，共 ${outfits.size} 套，优先展示最协调的组合。")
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
        condition: WeatherCondition,
        temp: Double,
        shuffle: Boolean = false
    ): List<Outfit> {
        val result = mutableListOf<Outfit>()
        val rnd = kotlin.random.Random

        // shuffle 模式下给每套的 score 加一个小幅随机抖动，让「刷新」后的排序/展示批次发生变化
        fun jitterScore(base: Int): Int =
            if (shuffle) (base + rnd.nextInt(-8, 9)).coerceIn(0, 100) else base

        // 连衣裙方案（若有）
        if (dresses.isNotEmpty()) {
            val dressList = if (shuffle) dresses.shuffled() else dresses
            for (dress in dressList.take(3)) {
                val shoe = pickShoes(shoes, condition, temp)
                val outerCandidates: List<ClothingItem?> = if (temp >= 22) {
                    listOf(null)
                } else {
                    val sortedOuter = outerwear.sortedByDescending { outerTempFit(it, temp) }
                    if (shuffle) sortedOuter.shuffled() else sortedOuter
                }.ifEmpty { listOf(null) }
                for (out in outerCandidates) {
                    val acc = pickAccessory(accessories, condition, temp)
                    val score = jitterScore(scoreOutfit(listOfNotNull(dress, out, shoe, acc)))
                    result.add(
                        Outfit(
                            name = "裙装方案",
                            top = null, outerwear = out, bottom = null, dress = dress,
                            shoes = shoe, accessory = acc,
                            reason = layer.reason,
                            tags = listOf("连衣裙", "优雅"),
                            score = score
                        )
                    )
                }
            }
        }

        // 上装 + 下装方案（核心，保证上衣+裤子结构完整）
        if (tops.isNotEmpty() && bottoms.isNotEmpty()) {
            // 内搭候选：真正的「内层打底」——保暖内搭/打底衫/长袖T恤。
            // 注意：毛衣、卫衣、针织衫属于「外层上装」，不应作为内搭（否则会出现「两件毛衣」叠穿的荒谬搭配）。
            val innerCandidates = tops.filter {
                it.subtype == ClothingSubtype.BASE_LAYER.label ||
                    it.subtype == ClothingSubtype.SWEATSHIRT.label ||
                    it.subtype == ClothingSubtype.T_SHIRT.label
            }

            // 主上装候选：排除掉纯内搭（BASE_LAYER），其余作为外层上装
            val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                .ifEmpty { tops }

            val topPicks = if (shuffle) {
                outerTops.shuffled().take(4)
            } else {
                outerTops.sortedByDescending { tempFit(it, temp) }.take(4)
            }
            val bottomPicks = if (shuffle) {
                bottoms.shuffled().take(4)
            } else {
                bottoms.sortedByDescending { tempFit(it, temp) }.take(4)
            }

            // 外套候选：把所有「适合当前温度」的外套都纳入，每件都生成一套搭配，
            // 避免「多件同类型外套（如两件羽绒服）只进一件」的遗漏。
            // 温度舒适（>=22℃）时无需外套，仅按 1 件 null 处理（即不穿外套的方案）。
            val outerCandidates: List<ClothingItem?> = if (temp >= 22) {
                listOf(null)
            } else {
                val suitable = outerwear.sortedByDescending { outerTempFit(it, temp) }
                if (suitable.isEmpty()) listOf(null) else if (shuffle) suitable.shuffled() else suitable
            }

            for (top in topPicks) {
                for (bottom in bottomPicks) {
                    // 颜色协调过滤
                    if (!colorHarmony(top.color, bottom.color)) continue

                    // 内搭：寒冷时需要叠加内层（避开与主上装重复，且内搭必须是「内层」类型）
                    val inner = if (layer.needLayering) {
                        pickInner(innerCandidates, top, temp)
                    } else null

                    // 每件外套各生成一套搭配，让用户能看到不同外套的组合
                    for (out in outerCandidates) {
                        val shoe = pickShoes(shoes, condition, temp)
                        val acc = pickAccessory(accessories, condition, temp)

                        val items = listOfNotNull(inner, top, out, bottom, shoe, acc)
                        val score = jitterScore(scoreOutfit(items))

                        val name = when {
                            layer.needLayering && inner != null -> "保暖叠穿"
                            out != null -> "外套搭配"
                            else -> if (score >= 70) "日常推荐" else "基础搭配"
                        }
                        val reason = buildReason(layer, inner, top, out, bottom)

                        result.add(
                            Outfit(
                                name = name,
                                top = top,
                                outerwear = out,
                                bottom = bottom,
                                dress = null,
                                shoes = shoe,
                                accessory = acc,
                                reason = reason,
                                tags = buildTags(top, bottom, inner),
                                inner = inner,
                                score = score
                            )
                        )
                    }
                }
            }
        }

        // 去重（同一套衣物组合只保留评分最高）
        return result
            .distinctBy { it.items.map { c -> c.id }.sorted() }
    }

    /** 选择内搭：优先保暖内搭/毛衣，其次避开与 top 同色 */
    private fun pickInner(candidates: List<ClothingItem>, top: ClothingItem, temp: Double): ClothingItem? {
        if (candidates.isEmpty()) return null
        return candidates
            .sortedByDescending { tempFit(it, temp) }
            .firstOrNull { it.id != top.id && colorHarmony(it.color, top.color) }
            ?: candidates.firstOrNull { it.id != top.id }
    }

    /** 外套温度适配度：越保暖的外套在越冷的天气得分越高，用于给多件外套排序 */
    private fun outerTempFit(item: ClothingItem, temp: Double): Int {
        var score = 0
        when (item.thickness) {
            "薄" -> if (temp > 15) score += 3 else if (temp > 8) score += 1
            "厚" -> if (temp < 8) score += 3 else if (temp < 15) score += 1
            "加厚" -> if (temp < 5) score += 4 else if (temp < 10) score += 2
            else -> score += 2
        }
        if (item.isWarm) {
            score += if (temp < 10) 3 else 1
        }
        return score
    }

    /** 温度适配度：温度与衣物厚薄/保暖匹配则更高 */
    private fun tempFit(item: ClothingItem, temp: Double): Int {
        var score = 0
        when (item.thickness) {
            "薄" -> if (temp > 20) score += 3 else if (temp > 12) score += 1
            "厚" -> if (temp < 10) score += 3 else if (temp < 18) score += 1
            "加厚" -> if (temp < 5) score += 4 else if (temp < 10) score += 2
            else -> score += 2 // 适中通用
        }
        if (item.isWarm) {
            score += if (temp < 10) 3 else 0
        }
        return score
    }

    /** 颜色协调：黑白灰米为百搭色，同色/邻近色协调 */
    private fun colorHarmony(c1: String, c2: String): Boolean {
        val neutral = setOf("黑色", "白色", "灰色", "米色", "卡其色")
        val a = ClothingColor.fromLabel(c1)
        val b = ClothingColor.fromLabel(c2)
        if (a == null || b == null) return true // 未识别/多色，放行
        if (c1 in neutral || c2 in neutral) return true
        if (a == b) return true // 同色系
        // 撞色但有层次（红+蓝牛仔等）也放行，避免过严
        return true
    }

    /** 打分：结构完整 + 颜色协调 + 风格一致 */
    private fun scoreOutfit(items: List<ClothingItem>): Int {
        if (items.isEmpty()) return 0
        var score = 50
        val cats = items.map { it.category }.toSet()
        // 结构完整加分
        if (ClothingCategory.TOP.label in cats) score += 10
        if (ClothingCategory.BOTTOM.label in cats || ClothingCategory.DRESS.label in cats) score += 10
        if (ClothingCategory.SHOES.label in cats) score += 6
        if (ClothingCategory.OUTERWEAR.label in cats) score += 6

        // 颜色：有识别出的非"未识别"颜色，且不都是同一色，协调性更好
        val colors = items.map { it.color }.filter { it != "未识别" && it != "花色/多色" }
        if (colors.size >= 2) score += 6
        if (colors.distinct().size >= 2) score += 4

        // 风格：重叠越多越协调
        val styles = items.flatMap { it.styleTags.split(",").map { s -> s.trim() }.filter { it.isNotBlank() } }
        val dup = styles.size - styles.distinct().size
        if (dup > 0) score += minOf(dup * 4, 8)

        return score.coerceIn(0, 100)
    }

    private fun pickShoes(list: List<ClothingItem>, condition: WeatherCondition, temp: Double): ClothingItem? {
        if (list.isEmpty()) return null
        if (condition.isRainy || condition.isSnowy) {
            list.firstOrNull { it.isWaterproof }?.let { return it }
        }
        return list.sortedByDescending { tempFit(it, temp) }.firstOrNull()
    }

    private fun pickAccessory(list: List<ClothingItem>, condition: WeatherCondition, temp: Double): ClothingItem? {
        if (list.isEmpty()) return null
        // 冷天优先围巾/手套，雨天优先帽子
        if (temp < 10) {
            list.firstOrNull { it.subtype == ClothingSubtype.SCARF.label }?.let { return it }
            list.firstOrNull { it.subtype == ClothingSubtype.GLOVES.label }?.let { return it }
        }
        if (condition.isRainy || condition.isSnowy) {
            list.firstOrNull { it.subtype == ClothingSubtype.HAT.label }?.let { return it }
        }
        return list.firstOrNull()
    }

    private fun buildReason(layer: Layer, inner: ClothingItem?, top: ClothingItem?, out: ClothingItem?, bottom: ClothingItem?): String {
        val sb = StringBuilder(layer.reason)
        if (inner != null && top != null) {
            sb.append("，内搭").append(inner.subtype.ifBlank { "打底" })
            sb.append(" + ").append(top.subtype.ifBlank { "上装" })
        } else if (top != null) {
            sb.append("，").append(top.subtype.ifBlank { "上装" })
        }
        if (out != null) sb.append(" + ").append(out.subtype.ifBlank { "外套" })
        if (bottom != null) sb.append(" + ").append(bottom.subtype.ifBlank { "下装" })
        return sb.toString()
    }

    private fun buildTags(top: ClothingItem, bottom: ClothingItem?, inner: ClothingItem?): List<String> {
        val tags = mutableListOf<String>()
        val topColor = ClothingColor.fromLabel(top.color)
        val bottomColor = bottom?.let { ClothingColor.fromLabel(it.color) }
        if (topColor != null && bottomColor != null) {
            tags.add("${topColor.label}+${bottomColor.label}")
        }
        val all = listOfNotNull(top, bottom, inner)
        all.flatMap { it.styleTags.split(",") }.map { it.trim() }.filter { it.isNotBlank() }
            .distinct().forEach { tags.add(it) }
        // 细分类型标签
        if (top.subtype.isNotBlank()) tags.add(top.subtype)
        if (bottom?.subtype?.isNotBlank() == true) tags.add(bottom.subtype)
        return tags.distinct()
    }

    /**
     * 「指定一件衣服搭配」：用户选任意一件衣服，围绕它补齐上装/下装/鞋子等，
     * 生成多套完整穿搭。选中的衣服固定作为其中的一个角色。
     *
     * @param anchor 用户选中的那件衣服
     * @param wardrobe 衣橱全部衣物
     * @param weather 当前天气
     */
    fun recommendForItem(
        anchor: ClothingItem,
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        shuffle: Boolean = false
    ): OutfitRecommendation {
        val temp = weather.temperature
        val condition = weather.condition
        val layer = Layer.fromTemperature(temp)
        val rnd = kotlin.random.Random
        // shuffle 模式下给 score 加小幅抖动，让「刷新」后批次顺序变化
        fun jitterScore(base: Int): Int =
            if (shuffle) (base + rnd.nextInt(-8, 9)).coerceIn(0, 100) else base

        val others = wardrobe.filter { it.id != anchor.id }
        // shuffle 时先打乱各类候选，让每次刷新选中的搭配不同（否则候选排序固定，刷新结果不变）
        val tops = others.filter { it.category == ClothingCategory.TOP.label }.let { if (shuffle) it.shuffled() else it }
        val outerwear = others.filter { it.category == ClothingCategory.OUTERWEAR.label }.let { if (shuffle) it.shuffled() else it }
        val bottoms = others.filter { it.category == ClothingCategory.BOTTOM.label }.let { if (shuffle) it.shuffled() else it }
        val dresses = others.filter { it.category == ClothingCategory.DRESS.label }
        val shoes = others.filter { it.category == ClothingCategory.SHOES.label }
        val accessories = others.filter { it.category == ClothingCategory.ACCESSORY.label }

        val result = mutableListOf<Outfit>()
        val anchorCategory = ClothingCategory.fromLabel(anchor.category)

        when (anchorCategory) {
            // 选中的是「上装」：固定为上装，补齐下装 + 鞋子（+ 外套）
            ClothingCategory.TOP -> {
                val isInner = anchor.subtype == ClothingSubtype.BASE_LAYER.label
                val bottomPicks = if (shuffle) bottoms.take(4) else bottoms.sortedByDescending { tempFit(it, temp) }.take(4)
                for (bottom in bottomPicks) {
                    if (!colorHarmony(anchor.color, bottom.color)) continue
                    val shoe = pickShoes(shoes, condition, temp)
                    val outers = outerOptions(outerwear, temp, shuffle)
                    for (out in outers) {
                        // 内搭型上装（保暖内搭）作主上装时，寒冷天搭配外套；否则直接作为上装
                        val (top, inner) = if (isInner && layer.needLayering) {
                            null to anchor
                        } else {
                            anchor to null
                        }
                        val items = listOfNotNull(inner, top, out, bottom, shoe)
                        result.add(
                            Outfit(
                                name = if (out != null) "外套搭配" else "日常搭配",
                                top = top, outerwear = out, bottom = bottom, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」为核心搭配",
                                tags = buildTags(top ?: anchor, bottom, inner),
                                inner = inner,
                                score = jitterScore(scoreOutfit(items))
                            )
                        )
                    }
                }
            }

            // 选中的是「外套」：固定为外套，补齐上装 + 下装 + 鞋子
            ClothingCategory.OUTERWEAR -> {
                val innerCandidates = tops.filter {
                    it.subtype == ClothingSubtype.BASE_LAYER.label ||
                        it.subtype == ClothingSubtype.SWEATSHIRT.label ||
                        it.subtype == ClothingSubtype.T_SHIRT.label
                }
                val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                    .ifEmpty { tops }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val shoe = pickShoes(shoes, condition, temp)
                        val items = listOfNotNull(inner, top, anchor, bottom, shoe)
                        result.add(
                            Outfit(
                                name = "外套搭配",
                                top = top, outerwear = anchor, bottom = bottom, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为外套",
                                tags = buildTags(top, bottom, inner),
                                inner = inner,
                                score = jitterScore(scoreOutfit(items))
                            )
                        )
                    }
                }
            }

            // 选中的是「下装」：固定为下装，补齐上装 + 鞋子（+ 外套）
            ClothingCategory.BOTTOM -> {
                val innerCandidates = tops.filter {
                    it.subtype == ClothingSubtype.BASE_LAYER.label ||
                        it.subtype == ClothingSubtype.SWEATSHIRT.label ||
                        it.subtype == ClothingSubtype.T_SHIRT.label
                }
                val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                    .ifEmpty { tops }
                val topPicks = if (shuffle) outerTops.take(4) else outerTops.sortedByDescending { tempFit(it, temp) }.take(4)
                for (top in topPicks) {
                    if (!colorHarmony(top.color, anchor.color)) continue
                    val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                    val shoe = pickShoes(shoes, condition, temp)
                    val outers = outerOptions(outerwear, temp, shuffle)
                    for (out in outers) {
                        val items = listOfNotNull(inner, top, out, anchor, shoe)
                        result.add(
                            Outfit(
                                name = if (out != null) "外套搭配" else "日常搭配",
                                top = top, outerwear = out, bottom = anchor, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为下装",
                                tags = buildTags(top, anchor, inner),
                                inner = inner,
                                score = jitterScore(scoreOutfit(items))
                            )
                        )
                    }
                }
            }

            // 选中的是「连衣裙」：固定为裙装，补齐鞋子（+ 外套）
            ClothingCategory.DRESS -> {
                val shoe = pickShoes(shoes, condition, temp)
                val outers = outerOptions(outerwear, temp, shuffle)
                for (out in outers) {
                    val items = listOfNotNull(anchor, out, shoe)
                    result.add(
                        Outfit(
                            name = "裙装搭配",
                            top = null, outerwear = out, bottom = null, dress = anchor,
                            shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                            reason = "以你选的连衣裙为核心搭配",
                            tags = listOf("连衣裙", anchor.color),
                            score = jitterScore(scoreOutfit(items))
                        )
                    )
                }
            }

            // 选中的是「鞋子」：固定为鞋子，补齐上装 + 下装（+ 外套）
            ClothingCategory.SHOES -> {
                val innerCandidates = tops.filter {
                    it.subtype == ClothingSubtype.BASE_LAYER.label ||
                        it.subtype == ClothingSubtype.SWEATSHIRT.label ||
                        it.subtype == ClothingSubtype.T_SHIRT.label
                }
                val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                    .ifEmpty { tops }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val outers = outerOptions(outerwear, temp, shuffle)
                        for (out in outers) {
                            val items = listOfNotNull(inner, top, out, bottom, anchor)
                            result.add(
                                Outfit(
                                    name = if (out != null) "外套搭配" else "日常搭配",
                                    top = top, outerwear = out, bottom = bottom, dress = null,
                                    shoes = anchor, accessory = pickAccessory(accessories, condition, temp),
                                    reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为鞋子",
                                    tags = buildTags(top, bottom, inner),
                                    inner = inner,
                                    score = jitterScore(scoreOutfit(items))
                                )
                            )
                        }
                    }
                }
            }

            // 配饰或未知：作为点缀，补齐完整穿搭
            else -> {
                val innerCandidates = tops.filter {
                    it.subtype == ClothingSubtype.BASE_LAYER.label ||
                        it.subtype == ClothingSubtype.SWEATSHIRT.label ||
                        it.subtype == ClothingSubtype.T_SHIRT.label
                }
                val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                    .ifEmpty { tops }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val outers = outerOptions(outerwear, temp, shuffle)
                        for (out in outers) {
                            val items = listOfNotNull(inner, top, out, bottom, pickShoes(shoes, condition, temp), anchor)
                            result.add(
                                Outfit(
                                    name = "配饰搭配",
                                    top = top, outerwear = out, bottom = bottom, dress = null,
                                    shoes = pickShoes(shoes, condition, temp),
                                    accessory = anchor,
                                    reason = "以你选的配饰为点缀",
                                    tags = buildTags(top, bottom, inner),
                                    inner = inner,
                                    score = jitterScore(scoreOutfit(items))
                                )
                            )
                        }
                    }
                }
            }
        }

        val sorted = result.distinctBy { it.items.map { c -> c.id }.sorted() }
            .sortedByDescending { it.score }
        val tips = mutableListOf(
            "已围绕你选的「${anchor.subtype.ifBlank { anchor.category }}」生成 ${sorted.size} 套搭配。",
            "当前气温 ${temp.toInt()}℃，${layer.description}。"
        )
        if (sorted.isEmpty()) {
            tips.add("衣橱中缺少能与之搭配的衣物，可在「衣橱缺口」里查看缺什么。")
        }
        return OutfitRecommendation(sorted, tips, weatherSummary(weather))
    }

    /** 外套选项：温度 >=22℃ 时返回 [null]（不穿外套），否则按适配度排序返回所有外套 */
    private fun outerOptions(outerwear: List<ClothingItem>, temp: Double, shuffle: Boolean = false): List<ClothingItem?> {
        if (temp >= 22) return listOf(null)
        return if (shuffle) outerwear.ifEmpty { listOf(null) } else outerwear.sortedByDescending { outerTempFit(it, temp) }.ifEmpty { listOf(null) }
    }

    private fun weatherSummary(weather: WeatherInfo): String =
        "${weather.cityName} ${weather.weatherDesc} ${weather.tempMin.toInt()}~${weather.tempMax.toInt()}℃，" +
            "当前 ${weather.temperature.toInt()}℃，湿度 ${weather.humidity}%"

    /**
     * 穿衣层级
     */
    enum class Layer(val description: String, val reason: String, val needLayering: Boolean) {
        HOT("清凉轻薄，短袖短裤即可", "天气炎热，选轻薄透气", false),
        WARM("单件上衣 + 长裤/裙装", "温度舒适，单层即可", false),
        COOL("加一件薄外套或针织", "稍凉，需加外套", false),
        COLD("厚外套 + 内搭叠穿", "偏冷，需外套 + 内搭叠穿", true),
        VERY_COLD("羽绒服 + 内搭打底叠穿保暖", "严寒，需羽绒服 + 内搭打底叠穿", true);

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

/**
 * AI 搭配增强接口（预留）。
 *
 * 接入腾讯云混元等大模型后实现此接口，对规则引擎产出的候选搭配做二次润色/重排/生成更自然的理由。
 */
interface OutfitAi {
    /** 对候选搭配重排/润色，返回优化后的结果（或原样返回） */
    suspend fun enhance(wardrobe: List<ClothingItem>, weather: WeatherInfo, candidates: List<Outfit>): List<Outfit>
}
