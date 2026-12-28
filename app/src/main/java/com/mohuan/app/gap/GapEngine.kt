package com.mohuan.app.gap

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingSubtype
import com.mohuan.app.data.Season

/**
 * 衣橱缺口分析引擎（升级版）。
 *
 * 从「只看类别有没有」升级为「**按当前季节**分析」：
 *  - 缺什么**类型**（上装/下装/外套/鞋/连衣裙/配饰），以及对应季节该有什么**细分类型**（如冬季该有羽绒服/毛衣）
 *  - 缺什么**颜色**（该季节的基础色/百搭色是否齐全）
 *  - 缺什么**风格/款式**（该季节常见风格，如通勤/休闲/运动是否覆盖）
 *
 * 全部按「当前季节」过滤统计：只算这个季节能穿的衣服（含四季通用）。
 */
class GapEngine {

    fun analyze(wardrobe: List<ClothingItem>, currentSeason: Season): GapAnalysis {
        val suggestions = mutableListOf<GapSuggestion>()
        val stats = mutableMapOf<String, Int>()

        // 各类别数量（全衣橱）
        ClothingCategory.entries.forEach { cat ->
            stats[cat.label] = wardrobe.count { it.category == cat.label }
        }

        val total = wardrobe.size
        if (total == 0) {
            return GapAnalysis(
                missingItems = emptyList(),
                stats = stats,
                summary = "衣橱还是空的，先拍照录入你的衣物，之后才能分析缺口。",
                season = currentSeason.label,
                seasonItemCount = 0
            )
        }

        // ===== 当前季节可穿衣物（季节匹配：含该季节 + 四季通用） =====
        val seasonClothing = wardrobe.filter { Season.matches(it.season, currentSeason) }

        // 季节空档：完全没有当季衣物
        if (seasonClothing.isEmpty()) {
            suggestions.add(
                GapSuggestion(
                    category = "应季衣物",
                    season = currentSeason.label,
                    reason = "衣橱中几乎没有${currentSeason.label}可穿衣物，建议先补充当季基础单品",
                    priority = 1,
                    items = expectedSubtypes(currentSeason),
                    colors = baseColors(),
                    styles = expectedStyles(currentSeason)
                )
            )
            return GapAnalysis(suggestions, stats, buildSummary(suggestions, total), currentSeason.label, 0)
        }

        // ===== 1. 按季节检查各类别 + 细分类型缺失 =====
        val seasonCats = seasonClothing.map { it.category }.toSet()
        val seasonSubtypes = seasonClothing.map { it.subtype }.filter { it.isNotBlank() }.toSet()

        if (ClothingCategory.TOP.label !in seasonCats) {
            suggestions.add(
                GapSuggestion(
                    category = "上装",
                    season = currentSeason.label,
                    reason = "当前季节缺少上装，无法完成基本搭配",
                    priority = 1,
                    items = expectedTopSubtypes(currentSeason),
                    colors = baseColors(),
                    styles = expectedStyles(currentSeason)
                )
            )
        }
        if (ClothingCategory.BOTTOM.label !in seasonCats) {
            suggestions.add(
                GapSuggestion(
                    category = "下装",
                    season = currentSeason.label,
                    reason = "当前季节缺少下装（裤/裙）",
                    priority = 1,
                    items = expectedBottomSubtypes(currentSeason),
                    colors = baseColors(),
                    styles = expectedStyles(currentSeason)
                )
            )
        }
        if (ClothingCategory.SHOES.label !in seasonCats) {
            suggestions.add(
                GapSuggestion(
                    category = "鞋子",
                    season = currentSeason.label,
                    reason = "当前季节缺少鞋子，整套搭配不完整",
                    priority = 2,
                    items = expectedShoeSubtypes(currentSeason),
                    colors = baseColors(),
                    styles = expectedStyles(currentSeason)
                )
            )
        }

        // 季节细分类型缺口：当前季节「该有的细分类型」里没有的
        checkSubtypeGaps(seasonSubtypes, currentSeason, suggestions)

        // ===== 2. 颜色缺口（当前季节衣物中缺基础色） =====
        val seasonColors = seasonClothing.map { it.color }.filter { it.isNotBlank() && it != "未识别" }.toSet()
        val missingBase = baseColors().filter { c -> seasonColors.none { it.contains(c) || c.contains(it) } }
        if (missingBase.isNotEmpty() && seasonClothing.size >= 3) {
            suggestions.add(
                GapSuggestion(
                    category = "基础色",
                    season = currentSeason.label,
                    reason = "当前季节缺少百搭基础色，搭配容易受限（建议补充 ${missingBase.joinToString("、")}）",
                    priority = 2,
                    items = listOf("基础色单品（黑色/白色/灰色/米色）"),
                    colors = missingBase,
                    styles = emptyList()
                )
            )
        }

        // ===== 3. 风格缺口（当前季节衣物风格覆盖） =====
        val seasonStyles = seasonClothing
            .flatMap { it.styleTags.split(",", "，").map { s -> s.trim() } }
            .filter { it.isNotBlank() }
            .toSet()
        val lackingStyles = expectedStyles(currentSeason).filter { s -> seasonStyles.none { it.contains(s) || s.contains(it) } }
        if (lackingStyles.isNotEmpty() && seasonClothing.size >= 3) {
            suggestions.add(
                GapSuggestion(
                    category = "风格款式",
                    season = currentSeason.label,
                    reason = "当前季节风格偏单一，缺少「${lackingStyles.joinToString("、")}」类单品",
                    priority = 3,
                    items = lackingStyles.map { "「$it」风格单品" },
                    colors = emptyList(),
                    styles = lackingStyles
                )
            )
        }

        // 去重、按优先级排序
        val unique = suggestions
            .distinctBy { "${it.category}_${it.colorOrStyleKey()}" }
            .sortedBy { it.priority }

        return GapAnalysis(
            missingItems = unique,
            stats = stats,
            summary = buildSummary(unique, total),
            season = currentSeason.label,
            seasonItemCount = seasonClothing.size
        )
    }

    private fun GapSuggestion.colorOrStyleKey(): String =
        (colors + styles + items).joinToString(",")

    // ===== 季节 → 应有的细分类型 =====

    private fun expectedSubtypes(season: Season): List<String> = when (season) {
        Season.SPRING -> listOf("薄外套（夹克/风衣）", "长袖衬衫/针织衫", "休闲裤/牛仔裤", "运动鞋")
        Season.SUMMER -> listOf("短袖T恤/背心", "短裤/薄裙", "凉鞋/拖鞋")
        Season.AUTUMN -> listOf("针织衫/卫衣", "夹克/风衣", "牛仔裤/休闲裤", "休闲鞋")
        Season.WINTER -> listOf("羽绒服/棉服", "毛衣/保暖内搭", "厚裤/加绒裤", "靴子/厚鞋")
        else -> listOf("上装", "下装", "鞋子")
    }

    private fun expectedTopSubtypes(season: Season): List<String> = when (season) {
        Season.SPRING -> listOf("长袖T恤", "衬衫", "针织衫", "薄卫衣")
        Season.SUMMER -> listOf("短袖T恤", "背心", "薄衬衫")
        Season.AUTUMN -> listOf("长袖T恤", "卫衣", "毛衣", "针织衫")
        Season.WINTER -> listOf("毛衣", "保暖内搭", "羽绒马甲", "卫衣")
        else -> listOf("上装")
    }

    private fun expectedBottomSubtypes(season: Season): List<String> = when (season) {
        Season.SPRING -> listOf("牛仔裤", "休闲裤", "运动裤")
        Season.SUMMER -> listOf("短裤", "薄裙子", "薄裤")
        Season.AUTUMN -> listOf("牛仔裤", "休闲裤", "工装裤", "卫裤")
        Season.WINTER -> listOf("厚牛仔裤", "加绒裤", "卫裤", "工装裤")
        else -> listOf("下装")
    }

    private fun expectedShoeSubtypes(season: Season): List<String> = when (season) {
        Season.SPRING -> listOf("运动鞋", "休闲鞋", "帆布鞋")
        Season.SUMMER -> listOf("凉鞋", "拖鞋", "透气运动鞋")
        Season.AUTUMN -> listOf("运动鞋", "休闲鞋", "靴子")
        Season.WINTER -> listOf("靴子", "保暖运动鞋", "棉鞋")
        else -> listOf("鞋子")
    }

    /** 当前季节该具备的关键细分类型（用于缺口检测） */
    private fun expectedKeySubtypes(season: Season): List<Pair<String, String>> = when (season) {
        Season.WINTER -> listOf(
            "羽绒服" to ClothingSubtype.DOWN_JACKET.label,
            "毛衣" to ClothingSubtype.SWEATER.label,
            "保暖内搭" to ClothingSubtype.BASE_LAYER.label
        )
        Season.SUMMER -> listOf(
            "短袖T恤" to ClothingSubtype.T_SHIRT.label,
            "短裤" to ClothingSubtype.SHORTS.label
        )
        Season.SPRING, Season.AUTUMN -> listOf(
            "长袖" to ClothingSubtype.SWEATSHIRT.label,
            "针织衫/毛衣" to ClothingSubtype.SWEATER.label,
            "薄外套" to ClothingSubtype.JACKET.label
        )
        else -> emptyList()
    }

    private fun checkSubtypeGaps(
        seasonSubtypes: Set<String>,
        season: Season,
        out: MutableList<GapSuggestion>
    ) {
        val needed = expectedKeySubtypes(season)
        // 对「长袖」「薄外套」这种可能对应多个细分类型的，做宽松匹配
        fun has(sub: String): Boolean = when (sub) {
            ClothingSubtype.SWEATSHIRT.label -> seasonSubtypes.any {
                it == ClothingSubtype.SWEATSHIRT.label || it == ClothingSubtype.T_SHIRT.label || it == ClothingSubtype.SHIRT.label
            }
            ClothingSubtype.SWEATER.label -> seasonSubtypes.any {
                it == ClothingSubtype.SWEATER.label || it == ClothingSubtype.KNITWEAR.label
            }
            ClothingSubtype.JACKET.label -> seasonSubtypes.any {
                it == ClothingSubtype.JACKET.label || it == ClothingSubtype.TRENCH_COAT.label ||
                    it == ClothingSubtype.DENIM_JACKET.label || it == ClothingSubtype.BLAZER.label ||
                    it == ClothingSubtype.CARDIGAN.label || it == ClothingSubtype.COTTON_COAT.label
            }
            else -> sub in seasonSubtypes
        }
        val missing = needed.filter { (_, sub) -> !has(sub) }
        if (missing.isEmpty()) return
        val items = missing.map { it.first }
        out.add(
            GapSuggestion(
                category = "季节类型",
                season = season.label,
                reason = "当前季节缺少 ${items.joinToString("、")} 这类关键单品，搭配会不完整",
                priority = 1,
                items = items,
                colors = baseColors(),
                styles = expectedStyles(season)
            )
        )
    }

    private fun baseColors(): List<String> = listOf("黑色", "白色", "灰色", "米色")

    private fun expectedStyles(season: Season): List<String> = when (season) {
        Season.WINTER -> listOf("保暖", "休闲", "通勤")
        Season.SUMMER -> listOf("清爽", "休闲", "运动")
        Season.SPRING, Season.AUTUMN -> listOf("休闲", "通勤", "简约")
        else -> listOf("休闲", "通勤")
    }

    private fun buildSummary(suggestions: List<GapSuggestion>, total: Int): String {
        if (total == 0) return "衣橱还是空的，先拍照录入你的衣物，之后才能分析缺口。"
        if (suggestions.isEmpty()) return "当前季节衣橱配置比较完整，暂无明显缺口，继续保持～"
        val top = suggestions.first()
        return "共发现 ${suggestions.size} 处可优化，优先补充「${top.category}」" +
            if (top.items.isNotEmpty()) "（如 ${top.items.take(2).joinToString("、")}）" else "。"
    }
}
