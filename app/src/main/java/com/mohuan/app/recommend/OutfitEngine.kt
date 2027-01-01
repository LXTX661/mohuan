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
        //    - 今日推荐模式：按当前实时气温，全部纳入，靠 tempFit 打分排序
        //    - 选具体季节：严格匹配该季节（含四季通用），并叠加「该季节不适合的厚度/保暖衣物剔除」
        //      —— 修复：之前用 matchesWithAdjacent 把相邻季节（点夏季把春/秋）也放进来，导致推荐乱
        //    先排除用户设置了「暂不推荐」的衣物
        val eligible = wardrobe.filter { !it.excluded }
        val available = eligible.filter { item ->
            if (todayMode) {
                true
            } else {
                Season.matches(item.season, season) && seasonAllowsThickness(item, season)
            }
        }

        if (available.isEmpty()) {
            tips.add("衣橱中还没有适合${season.label}的衣物，可在「衣橱缺口」里查看缺什么，或先添加应季衣物。")
            return OutfitRecommendation(emptyList(), tips, weatherSummary(weather))
        }

        // 3. 按类别分组（细分类型通过 subtype 判断内搭/外套等）
        val tops = available.filter { it.category == ClothingCategory.TOP.label }
        val outerwear = available.filter { it.category == ClothingCategory.OUTERWEAR.label }
        val bottoms = available.filter { it.category == ClothingCategory.BOTTOM.label }
        val dresses = available.filter { it.category == ClothingCategory.DRESS.label }
        val accessories = available.filter { it.category == ClothingCategory.ACCESSORY.label }

        // 鞋子的季节/温度过滤：按「当前气温 + 所在季节」判断这双鞋现在能不能穿。
        // 例：商丘 12 月（冬季/当前气温低）时，只留「冬季 / 春秋冬 / 同季」的鞋，
        //     纯夏季的凉鞋/拖鞋不该出现在推荐里（用户明确要求）。
        val rawShoes = available.filter { it.category == ClothingCategory.SHOES.label }
        val contextSeason = if (todayMode) inferSeasonFromWeather(weather) else season
        val filteredShoes = rawShoes.filter { shoeSeasonOk(it, temp, contextSeason) }
        if (rawShoes.isNotEmpty() && filteredShoes.isEmpty()) {
            tips.add("当前${contextSeason.label}气温下，衣橱里没有适合当季穿的鞋，建议补充应季鞋款。")
        }
        val shoes = filteredShoes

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
        // 本批搭配已用过的鞋 id：让不同搭配尽量配不同的鞋（多双鞋轮换），而不是全都配同一双
        val usedShoeIds = mutableSetOf<Long>()

        // shuffle 模式下给每套的 score 加一个小幅随机抖动，让「刷新」后的排序/展示批次发生变化
        fun jitterScore(base: Int): Int =
            if (shuffle) (base + rnd.nextInt(-8, 9)).coerceIn(0, 100) else base

        // 连衣裙方案（若有）
        if (dresses.isNotEmpty()) {
            val dressList = if (shuffle) dresses.shuffled() else dresses
            for (dress in dressList.take(3)) {
                val outerCandidates: List<ClothingItem?> = if (temp >= 22) {
                    listOf(null)
                } else {
                    val sortedOuter = outerwear.sortedByDescending { outerTempFit(it, temp) }
                    if (shuffle) sortedOuter.shuffled() else sortedOuter
                }.ifEmpty { listOf(null) }
                for (out in outerCandidates) {
                    val dressColors = listOfNotNull(dress.color, out?.color)
                    val dressStyles = listOfNotNull(dress.styleTags, out?.styleTags)
                        .flatMap { it.split(",").map { s -> s.trim() }.filter { s -> s.isNotBlank() } }
                    val shoe = pickShoesFor(shoes, condition, temp, dressColors, dressStyles, usedShoeIds)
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
            // 但「马甲/羽绒马甲」属中间层：穿马甲时里面必须再有一件内层衣服，
            // 所以马甲不能只当单件上装（否则会出现「马甲光着穿」的荒谬搭配）。
            val outerTops = tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }
                .ifEmpty { tops }
            // 可单独作为上装穿的上装（不含马甲；马甲由下方中间层逻辑处理）
            val normalTops = outerTops.filter { !Layering.isVest(it) }
            val vestTops = outerTops.filter { Layering.isVest(it) }

            val topPicks = if (shuffle) {
                normalTops.shuffled().take(4)
            } else {
                normalTops.sortedByDescending { tempFit(it, temp) }.take(4)
            }
            // 下装排序：温度适配 + 与上装的配色协调（避免永远选同一条裤子）
            val bottomPicks = if (shuffle) {
                bottoms.shuffled().take(4)
            } else {
                bottoms.sortedByDescending { b -> bottomRankScore(b, topPicks, temp) }.take(4)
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
                        // 马甲作为「中间层」：内搭 → 上装 → 马甲 → 外套。
                        // 只有这套已经有了内搭 inner（里层有一件衣服）时，马甲才参与（避免「马甲光着穿」）。
                        // 马甲 1 件即可（避免组合爆炸），按温度挑最合适的。
                        val midVest: ClothingItem? = if (layer.needLayering && inner != null && vestTops.isNotEmpty()) {
                            vestTops.sortedByDescending { tempFit(it, temp) }.firstOrNull()
                        } else null

                        // 鞋：在一套搭配的上下装/外套之间轮换不同鞋（多双鞋时），并考虑配色/风格协调
                        val outfitColors = listOfNotNull(top.color, bottom.color, out?.color, inner?.color, midVest?.color)
                        val outfitStyles = listOfNotNull(top.styleTags, bottom.styleTags, out?.styleTags, inner?.styleTags, midVest?.styleTags)
                            .flatMap { it.split(",").map { s -> s.trim() }.filter { s -> s.isNotBlank() } }
                        val shoe = pickShoesFor(shoes, condition, temp, outfitColors, outfitStyles, usedShoeIds)
                        val acc = pickAccessory(accessories, condition, temp)

                        val items = listOfNotNull(inner, top, midVest, out, bottom, shoe, acc)
                        val score = jitterScore(scoreOutfit(items))

                        val name = when {
                            midVest != null -> "保暖叠穿"
                            layer.needLayering && inner != null -> "保暖叠穿"
                            out != null -> "外套搭配"
                            else -> if (score >= 70) "日常推荐" else "基础搭配"
                        }
                        val reason = buildReason(layer, inner, top, out, bottom, midVest)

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
                                score = score,
                                vest = midVest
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

    /**
     * 季节-厚度合理性：选定某个季节时，剔除该季节明显穿不了的厚度/保暖衣物。
     * - 夏季：剔除「厚」「加厚」以及保暖衣物（羽绒服、厚毛衣等）
     * - 春季/秋季：剔除「加厚」（羽绒服级别）
     * - 冬季：全部允许
     */
    private fun seasonAllowsThickness(item: ClothingItem, season: Season): Boolean {
        return when (season) {
            Season.SUMMER -> !item.isWarm && item.thickness != "厚" && item.thickness != "加厚"
            Season.SPRING, Season.AUTUMN -> item.thickness != "加厚" && !item.isWarm
            else -> true // 冬季、四季通用等
        }
    }

    /**
     * 由天气（气温）推断「当前属于哪个季节」，与衣橱界面「按气温+日期判断季节」保持一致。
     * 仅用于鞋子等需要按当季过滤的场景（今日推荐模式没有显式季节参数）。
     */
    fun inferSeasonFromWeather(weather: WeatherInfo): Season {
        val t = weather.temperature
        val month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1
        val dateSeason = when (month) {
            3, 4, 5 -> Season.SPRING
            6, 7, 8 -> Season.SUMMER
            9, 10, 11 -> Season.AUTUMN
            else -> Season.WINTER
        }
        // 极端温度优先（≥28℃ 夏；≤4℃ 冬），舒适区间按日期判断
        return when {
            t >= 28.0 -> Season.SUMMER
            t <= 4.0 -> Season.WINTER
            t >= 22.0 -> if (dateSeason == Season.AUTUMN) Season.AUTUMN else Season.SPRING
            t >= 12.0 -> if (dateSeason == Season.SUMMER) Season.SUMMER else dateSeason
            else -> if (dateSeason == Season.SUMMER) Season.SUMMER else Season.WINTER
        }
    }

    /**
     * 鞋子当季可用性：一双鞋的「季节标签」是否包含当前季节。
     *
     * 规则（用户要求）：
     *  - 季节为「四季通用」（含全部四季）→ 永远可用
     *  - 鞋子的季节包含当前季节 → 可用（如 冬季、春秋冬 在冬季可用；夏季 在夏季可用）
     *  - 鞋子是纯夏季（如凉鞋、拖鞋，标「夏季」）→ 只在夏季/>28℃ 可用，其他季节剔除
     *  - 鞋子是纯春秋（标「春季」「秋季」不含冬）→ 冬季/低温（<10℃）剔除
     *  - 兜底（无法判断季节）：夏季则要求长袖/非凉鞋类（按 subtype 排除凉鞋/拖鞋）
     *
     * @param temp 当前气温
     * @param season 当前季节（由气温/日期推断或用户所选）
     */
    fun shoeSeasonOk(shoe: ClothingItem, temp: Double, season: Season): Boolean {
        val seasons = shoe.season.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }
        // 四季通用 / 无季节信息：允许（仅极端情况用 subtype 兜底）
        val allSeason = seasons.isEmpty() || seasons.any { it == Season.ALL_SEASON.label || it == "四季" }
        if (allSeason) {
            // 极热天仍排除凉鞋以外的？不处理；凉鞋标了夏季会被下面分支排除
            return true
        }
        val s = seasons.mapNotNull { Season.fromLabel(it) }
        val hasCurrent = s.any { it == season }
        // 纯夏季鞋（含凉鞋/拖鞋）只在夏季且温度够热时才穿
        val isSummerShoe = shoe.subtype.contains("凉鞋") || shoe.subtype.contains("拖鞋") ||
            (s.isNotEmpty() && s.all { it == Season.SUMMER })
        if (isSummerShoe) {
            return season == Season.SUMMER && temp >= 24.0
        }
        if (hasCurrent) return true
        // 不含当前季节：冬季/低温时，不含冬季的春秋鞋（如单鞋、帆布鞋）也剔除
        if (season == Season.WINTER || temp < 10.0) {
            return s.any { it == Season.WINTER }
        }
        // 其他季节：只要不是「纯夏季」的鞋，春秋鞋/四季鞋都可用；纯冬季鞋（雪地靴等）在夏季剔除
        if (season == Season.SUMMER) {
            return s.any { it == Season.SUMMER } || s.any { it == Season.SPRING || it == Season.AUTUMN }
        }
        return true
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

    // ============ 审美规则（色彩理论 + 风格/场合协调） ============

    /** 中性色（百搭色）：与任何颜色都能搭 */
    private val neutralColors = setOf("黑色", "白色", "灰色", "米色", "卡其色")

    /** 暖色系 */
    private val warmColors = setOf("红色", "橙色", "黄色", "棕色", "粉色", "紫色")

    /** 冷色系 */
    private val coolColors = setOf("蓝色", "绿色", "牛仔蓝")

    /** 容易撞色打架的颜色对（都饱和且互补）——同时出现时扣分 */
    private val clashingPairs = setOf(
        "红色|绿色", "绿色|红色",
        "黄色|紫色", "紫色|黄色",
        "橙色|蓝色", "蓝色|橙色",
        "红色|紫色", "紫色|红色"
    )

    /** 同色系/邻近色对（搭配起来柔和统一，加分） */
    private val analogousPairs = setOf(
        "蓝色|牛仔蓝", "牛仔蓝|蓝色",
        "蓝色|灰色", "灰色|蓝色",
        "米色|卡其色", "卡其色|米色",
        "棕色|卡其色", "卡其色|棕色",
        "粉色|红色", "红色|粉色",
        "黄色|橙色", "橙色|黄色",
        "绿色|牛仔蓝", "牛仔蓝|绿色",
        "棕色|米色", "米色|棕色"
    )

    /** 风格冲突对：同一套里出现两种对立风格会显得不伦不类 */
    private val styleConflicts = setOf(
        "运动|商务", "商务|运动",
        "运动|正装", "正装|运动",
        "运动|优雅", "优雅|运动",
        "甜美|商务", "商务|甜美",
        "甜美|正装", "正装|甜美",
        "街头|商务", "商务|街头",
        "街头|正装", "正装|街头",
        "户外|商务", "商务|户外",
        "户外|正装", "正装|户外"
    )

    /**
     * 颜色搭配是否协调（硬过滤）：只有「明显撞色（饱和互补对）」才判不协调，
     * 其余都放行，由 scoreOutfit 再按协调度打分。
     */
    private fun colorHarmony(c1: String, c2: String): Boolean {
        if (c1.isBlank() || c2.isBlank()) return true
        if (c1 == "未识别" || c2 == "未识别" || c1 == "花色/多色" || c2 == "花色/多色" || c1 == "花色" || c2 == "花色" || c1 == "多色" || c2 == "多色") return true
        if (c1 in neutralColors || c2 in neutralColors) return true // 中性色百搭
        if (c1 == c2) return true // 同色系
        // 明确撞色对 → 不协调
        if ("$c1|$c2" in clashingPairs) return false
        return true
    }

    /**
     * 颜色搭配得分（0~N）：
     * - 中性色 + 任意色 → +8（最稳妥的高级配色）
     * - 同色系/邻近色 → +6（柔和统一）
     * - 冷暖呼应（同属暖色或同属冷色）→ +4
     * - 三色原则：全身有效颜色≤3 → +4；>4 → -4
     * - 出现撞色对 → 每个 -5
     */
    /**
     * 下装排序分（推荐引擎里选裤子的次序）：
     * 温度适配 * 10 + 配色协调分 + 颜色对比奖励。
     * 为什么要有「颜色对比奖励」：`colorScore` 里「中性色 + 任意色」都是 8 分，
     * 灰裤和黑裤同分 → 永远选到排序在前的同一条（用户反馈：截图试穿每次都是同一条灰裤）。
     * 这里给「和上装颜色不同」+2、相同 −2，让上衣颜色一变，选到的裤子也跟着变。
     */
    fun bottomRankScore(bottom: ClothingItem, tops: List<ClothingItem>, temp: Double): Int {
        val base = tempFit(bottom, temp) * 10
        val bestTop = tops.maxByOrNull { t -> colorHarmony(t.color, bottom.color) && colorScore(listOf(t.color, bottom.color)) >= 0 }
        val pairScore = if (bestTop != null) colorScore(listOf(bestTop.color, bottom.color)) else 0
        val contrast = if (bestTop != null && bestTop.color.isNotBlank() && bottom.color.isNotBlank()) {
            if (bestTop.color != bottom.color) 2 else -2
        } else 0
        // 平滑打散：中性色下装（灰/黑/白）之间的 colorScore 相同 → 排序永远固定，永远是同一条。
        // 用「上衣颜色 + 裤子 id」做一个稳定但随上衣变化的偏移，让换一件上衣挑到不同裤子。
        val anchorColor = bestTop?.color ?: tops.firstOrNull()?.color ?: ""
        val tieBreak = if (anchorColor.isNotBlank()) {
            // 稳定伪随机（0~3），幅度小于「对比 +2」，只在真正打平时决定胜负
            var h = anchorColor.hashCode() * 31 + bottom.id.hashCode()
            h = h xor (h shr 16)
            (h and 0x7FFFFFFF) % 4
        } else 0
        return base + pairScore + contrast + tieBreak
    }

    private fun colorScore(colors: List<String>): Int {
        // 「花色/多色」与识别结果里可能出现的「花色」「多色」都视为无固定主色，不参与配色加减分
        val valid = colors.filter { it.isNotBlank() && it != "未识别" && it != "花色/多色" && it != "花色" && it != "多色" }
        if (valid.isEmpty()) return 0
        var s = 0
        var neutralCount = 0
        for (c in valid) if (c in neutralColors) neutralCount++

        // 两两关系评分
        val pairs = valid.distinct().toList()
        for (i in pairs.indices) {
            for (j in i + 1 until pairs.size) {
                val a = pairs[i]; val b = pairs[j]
                if (a in neutralColors || b in neutralColors) {
                    s += 8
                } else if ("$a|$b" in analogousPairs) {
                    s += 6
                } else if ("$a|$b" in clashingPairs) {
                    s -= 5
                } else if (a in warmColors && b in warmColors) {
                    s += 4
                } else if (a in coolColors && b in coolColors) {
                    s += 4
                } else {
                    s += 2 // 冷暖混搭，不算错但不突出
                }
            }
        }
        // 三色原则
        val distinctColors = valid.distinct()
        when {
            distinctColors.size <= 3 -> s += 4
            distinctColors.size == 4 -> s -= 2
            distinctColors.size >= 5 -> s -= 5
        }
        // 纯中性色（黑白灰）很高级，但全黑全白单调
        if (neutralCount == distinctColors.size) {
            s += if (distinctColors.size >= 2) 3 else -2
        }
        return s
    }

    /** 风格协调得分：风格标签重合加分，对立风格扣分 */
    private fun styleScore(items: List<ClothingItem>): Int {
        val allStyles = items.flatMap { it.styleTags.split(",").map { x -> x.trim() }.filter { it.isNotBlank() } }
        if (allStyles.isEmpty()) return 0
        var s = 0
        // 重合风格
        val dup = allStyles.size - allStyles.distinct().size
        if (dup > 0) s += minOf(dup * 4, 10)
        // 对立风格
        val distinct = allStyles.distinct().toList()
        for (i in distinct.indices) {
            for (j in i + 1 until distinct.size) {
                if ("${distinct[i]}|${distinct[j]}" in styleConflicts) s -= 6
            }
        }
        return s
    }

    /**
     * 综合审美打分（0~100）：
     * 结构完整 + 色彩协调 + 风格一致 + 厚薄统一 + 鞋与整体协调
     */
    private fun scoreOutfit(items: List<ClothingItem>): Int {
        if (items.isEmpty()) return 0
        var score = 40
        val cats = items.map { it.category }.toSet()

        // 1. 结构完整
        if (ClothingCategory.TOP.label in cats) score += 8
        if (ClothingCategory.BOTTOM.label in cats || ClothingCategory.DRESS.label in cats) score += 8
        if (ClothingCategory.SHOES.label in cats) score += 5
        if (ClothingCategory.OUTERWEAR.label in cats) score += 4

        // 2. 色彩（核心审美项）
        score += colorScore(items.map { it.color }).coerceIn(-10, 20)

        // 3. 风格/场合
        score += styleScore(items).coerceIn(-10, 12)

        // 4. 厚薄统一：上下装厚薄差太大（如薄T恤+加厚裤子）不协调
        val garmentThick = items.filter { it.category == ClothingCategory.TOP.label || it.category == ClothingCategory.BOTTOM.label }
            .map { thicknessRank(it.thickness) }
        if (garmentThick.size >= 2 && (garmentThick.max() - garmentThick.min()) >= 2) score -= 4

        // 5. 鞋与整体协调：鞋颜色与身上某件同色系/中性色 → 加分（鞋子呼应全身）
        val shoes = items.filter { it.category == ClothingCategory.SHOES.label }
        val others = items.filter { it.category != ClothingCategory.SHOES.label }
        if (shoes.isNotEmpty() && others.isNotEmpty()) {
            val shoeColor = shoes.first().color
            val matched = others.any { it.color == shoeColor || (shoeColor in neutralColors) || (it.color in neutralColors) }
            if (matched) score += 3
        }

        return score.coerceIn(0, 100)
    }

    /** 厚度量化：薄=0 适中=1 厚=2 加厚=3 */
    private fun thicknessRank(t: String): Int = when (t) {
        "薄" -> 0
        "适中" -> 1
        "厚" -> 2
        "加厚" -> 3
        else -> 1
    }

    private fun pickShoes(list: List<ClothingItem>, condition: WeatherCondition, temp: Double): ClothingItem? {
        if (list.isEmpty()) return null
        if (condition.isRainy || condition.isSnowy) {
            list.firstOrNull { it.isWaterproof }?.let { return it }
        }
        return list.sortedByDescending { tempFit(it, temp) }.firstOrNull()
    }

    /**
     * 为一套搭配挑鞋（支持「多双鞋轮换 + 配色/风格协调」）：
     *  - 先给每双鞋打分：天气/温度适配 + 与这套搭配（上衣/下装/外套）的配色呼应 + 风格一致
     *  - 若这次还没有被用过的鞋，优先从「未用过」的鞋里挑最高分 → 让不同的搭配配不同的鞋
     *  - 当全部鞋都已用过一轮，清空记录重新循环（避免多套只配同一双）
     * @param usedShoeIds 已在本批搭配中用过的鞋 id（会被本函数修改）
     */
    private fun pickShoesFor(
        list: List<ClothingItem>,
        condition: WeatherCondition,
        temp: Double,
        outfitColors: List<String>,
        outfitStyles: List<String>,
        usedShoeIds: MutableSet<Long>
    ): ClothingItem? {
        if (list.isEmpty()) return null
        // 全部鞋都用过一轮 → 重置，重新开始分配（多双循环使用）
        if (usedShoeIds.size >= list.size) usedShoeIds.clear()

        fun scoreShoe(s: ClothingItem): Int {
            var sc = 10
            sc += tempFit(s, temp)
            if (condition.isRainy || condition.isSnowy) {
                if (s.isWaterproof) sc += 5
            }
            // 配色呼应：鞋色是中性色，或与身上某件同色/邻近色 → 加分
            val shoeColor = s.color
            if (shoeColor in neutralColors) sc += 4
            else if (outfitColors.any { colorHarmony(it, shoeColor) && it == shoeColor }) sc += 3
            else if (outfitColors.any { "$it|$shoeColor" in analogousPairs || "$shoeColor|$it" in analogousPairs }) sc += 2
            // 风格一致
            val shoeStyles = s.styleTags.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (shoeStyles.any { it in outfitStyles }) sc += 3
            return sc
        }

        val unused = list.filter { it.id !in usedShoeIds }
        val pool = if (unused.isNotEmpty()) unused else list
        val chosen = pool.sortedByDescending { scoreShoe(it) }.firstOrNull() ?: return null
        usedShoeIds.add(chosen.id)
        return chosen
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

    private fun buildReason(
        layer: Layer,
        inner: ClothingItem?,
        top: ClothingItem?,
        out: ClothingItem?,
        bottom: ClothingItem?,
        vest: ClothingItem? = null
    ): String {
        val sb = StringBuilder(layer.reason)
        if (inner != null && top != null) {
            sb.append("，内搭").append(inner.subtype.ifBlank { "打底" })
            sb.append(" + ").append(top.subtype.ifBlank { "上装" })
        } else if (top != null) {
            sb.append("，").append(top.subtype.ifBlank { "上装" })
        }
        // 马甲是中间层：上装/内搭之外、外套之内
        if (vest != null) sb.append(" + ").append(vest.subtype.ifBlank { "马甲" })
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

        val others = wardrobe.filter { it.id != anchor.id && !it.excluded }
        // shuffle 时先打乱各类候选，让每次刷新选中的搭配不同（否则候选排序固定，刷新结果不变）
        val tops = others.filter { it.category == ClothingCategory.TOP.label }.let { if (shuffle) it.shuffled() else it }
        val outerwear = others.filter { it.category == ClothingCategory.OUTERWEAR.label }.let { if (shuffle) it.shuffled() else it }
        val bottoms = others.filter { it.category == ClothingCategory.BOTTOM.label }.let { if (shuffle) it.shuffled() else it }
        val dresses = others.filter { it.category == ClothingCategory.DRESS.label }
        // 鞋子同样按当前季节/气温过滤（圆领：夏季鞋在冬天不会出现）
        val shoes = others.filter { it.category == ClothingCategory.SHOES.label }
            .filter { shoeSeasonOk(it, temp, inferSeasonFromWeather(weather)) }
        val accessories = others.filter { it.category == ClothingCategory.ACCESSORY.label }

        val result = mutableListOf<Outfit>()
        val anchorCategory = ClothingCategory.fromLabel(anchor.category)
        // 本批搭配已用过的鞋 id：多双鞋时让不同搭配轮换着配鞋
        val usedShoeIds = mutableSetOf<Long>()
        fun stylesOf(vararg items: ClothingItem?): List<String> =
            items.filterNotNull().flatMap { it.styleTags.split(",").map { s -> s.trim() }.filter { s -> s.isNotBlank() } }

        when (anchorCategory) {
            // 选中的是「上装」：固定为上装，补齐下装 + 鞋子（+ 外套）
            ClothingCategory.TOP -> {
                val isInner = anchor.subtype == ClothingSubtype.BASE_LAYER.label
                // 选中的是马甲：马甲必须穿在内搭之上、外套之下 —— 必须再补一件内搭（内层）和外套
                val isVest = Layering.isVest(anchor)
                // 选裤排序：温度适配 + 与锚点（截图上衣）的配色协调度 + 颜色对比奖励
                // 之前只按 tempFit（温度）排，同温度下顺序固定 → 永远选中同一条裤子（用户反馈：
                // 截图试穿每次都是同一条灰裤+白鞋）。加上配色分和对比奖励后，不同颜色的上衣会挑到不同的裤子。
                val bottomPicks = if (shuffle) bottoms.take(4) else bottoms.sortedByDescending { bottomRankScore(it, listOf(anchor), temp) }.take(4)
                // 马甲场景的内搭候选：真正的内层（打底/长袖T/毛衣/卫衣都可作马甲里的衣服）
                val vestInnerCandidates = tops.filter { !Layering.isVest(it) }
                for (bottom in bottomPicks) {
                    if (!colorHarmony(anchor.color, bottom.color)) continue
                    val outers = outerOptions(outerwear, temp, shuffle)
                    for (out in outers) {
                        // 内搭型上装（保暖内搭）作主上装时，寒冷天搭配外套；否则直接作为上装
                        val (top, inner) = if (isInner && layer.needLayering) {
                            null to anchor
                        } else {
                            anchor to null
                        }
                        // 马甲：作为中间层，里面必须穿一件内搭
                        val vest = if (isVest) anchor else null
                        val midInner = vest?.let { pickInner(vestInnerCandidates, it, temp) }
                        val shoe = pickShoesFor(
                            shoes, condition, temp,
                            listOfNotNull(bottom.color, out?.color, anchor.color, midInner?.color),
                            stylesOf(bottom, out, anchor, midInner), usedShoeIds
                        )
                        val items = if (vest != null) {
                            listOfNotNull(midInner, vest, out, bottom, shoe)
                        } else {
                            listOfNotNull(inner, top, out, bottom, shoe)
                        }
                        result.add(
                            Outfit(
                                name = when {
                                    vest != null && out != null -> "马甲叠穿"
                                    out != null -> "外套搭配"
                                    else -> "日常搭配"
                                },
                                top = if (vest != null) null else top,
                                outerwear = out, bottom = bottom, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = if (vest != null) {
                                    "以你选的「${anchor.subtype.ifBlank { anchor.category }}」为中间层：内搭 + 马甲" +
                                        (if (out != null) " + ${out.subtype.ifBlank { "外套" }}" else "")
                                } else {
                                    "以你选的「${anchor.subtype.ifBlank { anchor.category }}」为核心搭配"
                                },
                                tags = buildTags(top ?: anchor, bottom, if (vest != null) midInner else inner),
                                inner = if (vest != null) midInner else inner,
                                score = jitterScore(scoreOutfit(items)),
                                vest = vest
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
                // 主上装候选：排除纯内搭（BASE_LAYER）和马甲（马甲是中间层，单独处理）
                val outerTops = tops.filter {
                    it.subtype != ClothingSubtype.BASE_LAYER.label && !Layering.isVest(it)
                }.ifEmpty { tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }.ifEmpty { tops } }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val shoe = pickShoesFor(
                            shoes, condition, temp,
                            listOfNotNull(top.color, anchor.color, bottom.color, inner?.color),
                            stylesOf(top, anchor, bottom, inner), usedShoeIds
                        )
                        // 中间层马甲：外套分支里若有马甲且本套有内搭，作为中间层穿在内搭与外套之间
                        val vest = if (layer.needLayering && inner != null) {
                            tops.filter { Layering.isVest(it) }.sortedByDescending { tempFit(it, temp) }.firstOrNull()
                        } else null
                        val items = listOfNotNull(inner, top, vest, anchor, bottom, shoe)
                        result.add(
                            Outfit(
                                name = "外套搭配",
                                top = top, outerwear = anchor, bottom = bottom, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为外套",
                                tags = buildTags(top, bottom, inner),
                                inner = inner,
                                score = jitterScore(scoreOutfit(items)),
                                vest = vest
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
                // 主上装候选排除马甲（马甲是中间层，不能当单件上装穿）
                val outerTops = tops.filter {
                    it.subtype != ClothingSubtype.BASE_LAYER.label && !Layering.isVest(it)
                }.ifEmpty { tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }.ifEmpty { tops } }
                val topPicks = if (shuffle) outerTops.take(4) else outerTops.sortedByDescending { tempFit(it, temp) }.take(4)
                // 中间层马甲（有内搭时参与）
                val vestHere = tops.filter { Layering.isVest(it) }.sortedByDescending { tempFit(it, temp) }.firstOrNull()
                for (top in topPicks) {
                    if (!colorHarmony(top.color, anchor.color)) continue
                    val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                    val outers = outerOptions(outerwear, temp, shuffle)
                    for (out in outers) {
                        val vest = if (layer.needLayering && inner != null) vestHere else null
                        val shoe = pickShoesFor(
                            shoes, condition, temp,
                            listOfNotNull(top.color, anchor.color, out?.color, inner?.color, vest?.color),
                            stylesOf(top, anchor, out, inner, vest), usedShoeIds
                        )
                        val items = listOfNotNull(inner, top, vest, out, anchor, shoe)
                        result.add(
                            Outfit(
                                name = if (out != null || vest != null) "外套搭配" else "日常搭配",
                                top = top, outerwear = out, bottom = anchor, dress = null,
                                shoes = shoe, accessory = pickAccessory(accessories, condition, temp),
                                reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为下装",
                                tags = buildTags(top, anchor, inner),
                                inner = inner,
                                score = jitterScore(scoreOutfit(items)),
                                vest = vest
                            )
                        )
                    }
                }
            }

            // 选中的是「连衣裙」：固定为裙装，补齐鞋子（+ 外套）
            ClothingCategory.DRESS -> {
                val outers = outerOptions(outerwear, temp, shuffle)
                for (out in outers) {
                    val shoe = pickShoesFor(
                        shoes, condition, temp,
                        listOfNotNull(anchor.color, out?.color),
                        stylesOf(anchor, out), usedShoeIds
                    )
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
                // 主上装候选排除马甲（马甲是中间层，不能当单件上装穿）
                val outerTops = tops.filter {
                    it.subtype != ClothingSubtype.BASE_LAYER.label && !Layering.isVest(it)
                }.ifEmpty { tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }.ifEmpty { tops } }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val outers = outerOptions(outerwear, temp, shuffle)
                        for (out in outers) {
                            // 中间层马甲（有内搭时参与）
                            val vest = if (layer.needLayering && inner != null) {
                                tops.filter { Layering.isVest(it) }.sortedByDescending { tempFit(it, temp) }.firstOrNull()
                            } else null
                            val items = listOfNotNull(inner, top, vest, out, bottom, anchor)
                            result.add(
                                Outfit(
                                    name = if (out != null) "外套搭配" else "日常搭配",
                                    top = top, outerwear = out, bottom = bottom, dress = null,
                                    shoes = anchor, accessory = pickAccessory(accessories, condition, temp),
                                    reason = "以你选的「${anchor.subtype.ifBlank { anchor.category }}」作为鞋子",
                                    tags = buildTags(top, bottom, inner),
                                    inner = inner,
                                    score = jitterScore(scoreOutfit(items)),
                                    vest = vest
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
                // 主上装候选排除马甲（马甲是中间层，不能当单件上装穿）
                val outerTops = tops.filter {
                    it.subtype != ClothingSubtype.BASE_LAYER.label && !Layering.isVest(it)
                }.ifEmpty { tops.filter { it.subtype != ClothingSubtype.BASE_LAYER.label }.ifEmpty { tops } }
                val topPicks = if (shuffle) outerTops.take(3) else outerTops.sortedByDescending { tempFit(it, temp) }.take(3)
                val bottomPicks = if (shuffle) bottoms.take(3) else bottoms.sortedByDescending { tempFit(it, temp) }.take(3)
                for (top in topPicks) {
                    for (bottom in bottomPicks) {
                        if (!colorHarmony(top.color, bottom.color)) continue
                        val inner = if (layer.needLayering) pickInner(innerCandidates, top, temp) else null
                        val outers = outerOptions(outerwear, temp, shuffle)
                        for (out in outers) {
                            // 中间层马甲（有内搭时参与）
                            val vest = if (layer.needLayering && inner != null) {
                                tops.filter { Layering.isVest(it) }.sortedByDescending { tempFit(it, temp) }.firstOrNull()
                            } else null
                            val shoe = pickShoesFor(
                                shoes, condition, temp,
                                listOfNotNull(top.color, bottom.color, out?.color, vest?.color),
                                stylesOf(top, bottom, out, inner, vest), usedShoeIds
                            )
                            val items = listOfNotNull(inner, top, vest, out, bottom, shoe, anchor)
                            result.add(
                                Outfit(
                                    name = "配饰搭配",
                                    top = top, outerwear = out, bottom = bottom, dress = null,
                                    shoes = shoe,
                                    accessory = anchor,
                                    reason = "以你选的配饰为点缀",
                                    tags = buildTags(top, bottom, inner),
                                    inner = inner,
                                    score = jitterScore(scoreOutfit(items)),
                                    vest = vest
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
    /**
     * 对候选搭配重排/润色，返回优化后的结果（或原样返回）。
     * @param season 目标季节；传 null 表示「今日推荐」（按实时气温，不锁定季节）
     */
    suspend fun enhance(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        season: Season? = null,
        /** 个人形象诊断描述（色彩季型/体型/脸型），为空则不做个人化重排 */
        profileText: String = ""
    ): List<Outfit>

    /**
     * 「场景搜索」：按用户输入的场景（如「去上班」「约会」「去海边」）从候选搭配里
     * 筛选出合适的搭配并排序、写理由。返回适合该场景的搭配列表（可能为空）。
     * 默认实现：不做过滤（返回空，由调用方走本地关键词兜底）。
     */
    suspend fun filterByScenario(
        wardrobe: List<ClothingItem>,
        weather: WeatherInfo,
        candidates: List<Outfit>,
        scenario: String,
        season: Season? = null
    ): List<Outfit> = emptyList()
}
