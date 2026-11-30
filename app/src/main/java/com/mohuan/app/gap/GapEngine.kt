package com.mohuan.app.gap

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season

/**
 * 衣橱缺口分析引擎
 *
 * 根据「现有衣物类别/季节分布 + 当前季节」诊断缺失的单品，给出购买建议。
 */
class GapEngine {

    fun analyze(wardrobe: List<ClothingItem>, currentSeason: Season): GapAnalysis {
        val suggestions = mutableListOf<GapSuggestion>()
        val stats = mutableMapOf<String, Int>()

        // 统计各类别数量
        ClothingCategory.entries.forEach { cat ->
            stats[cat.label] = wardrobe.count { it.category == cat.label }
        }

        val total = wardrobe.size

        // 基础必备单品检查（不区分季节）
        val hasTop = hasCategory(wardrobe, ClothingCategory.TOP)
        val hasBottom = hasCategory(wardrobe, ClothingCategory.BOTTOM)
        val hasOuterwear = hasCategory(wardrobe, ClothingCategory.OUTERWEAR)
        val hasShoes = hasCategory(wardrobe, ClothingCategory.SHOES)

        if (!hasTop) suggestions.add(GapSuggestion("上装", "四季", "衣橱中缺少上装，无法完成基本搭配", 1))
        if (!hasBottom) suggestions.add(GapSuggestion("下装", "四季", "缺少下装（裤/裙），穿搭无法成型", 1))
        if (!hasOuterwear) suggestions.add(GapSuggestion("外套", "四季", "缺少外套，换季与早晚温差时无衣可搭", 2))
        if (!hasShoes) suggestions.add(GapSuggestion("鞋子", "四季", "缺少鞋子，整套搭配不完整", 2))

        // 按当前季节检查应季衣物
        val seasonClothing = wardrobe.filter {
            val s = Season.fromLabel(it.season) ?: Season.ALL_SEASON
            s == currentSeason || s == Season.ALL_SEASON
        }
        if (seasonClothing.isEmpty() && total > 0) {
            suggestions.add(
                GapSuggestion("应季衣物", currentSeason.label, "衣橱中几乎没有${currentSeason.label}可穿衣物，建议补充应季单品", 1)
            )
        }

        // 当前季节的应季外套/保暖检查
        if (currentSeason == Season.WINTER || currentSeason == Season.AUTUMN) {
            val warm = wardrobe.any { it.isWarm && it.category == ClothingCategory.OUTERWEAR.label }
            if (!warm) {
                suggestions.add(GapSuggestion("保暖外套", currentSeason.label, "缺少${currentSeason.label}保暖外套（羽绒服/棉服/大衣）", 1))
            }
        }
        if (currentSeason == Season.SUMMER) {
            val lightTop = wardrobe.any {
                it.category == ClothingCategory.TOP.label && it.thickness == "薄"
            }
            if (!lightTop && hasTop) {
                suggestions.add(GapSuggestion("轻薄上装", "夏季", "夏季缺少轻薄短袖/背心", 2))
            }
        }

        // 鞋子多样化检查
        val shoeCount = stats[ClothingCategory.SHOES.label] ?: 0
        if (shoeCount in 1..2) {
            suggestions.add(GapSuggestion("鞋子", "四季", "鞋子数量较少，建议补充不同场景鞋款（运动/通勤/正式）", 3))
        }

        // 颜色多样性提示
        val colors = wardrobe.map { it.color }.filter { it != "未识别" }.toSet()
        if (colors.size <= 2 && total >= 5) {
            suggestions.add(GapSuggestion("配色单品", "四季", "衣橱颜色较为单一（${colors.joinToString("、")}），建议补充百搭色（黑白灰米）或亮色点睛", 3))
        }

        // 去重、按优先级排序
        val unique = suggestions.distinctBy { "${it.category}_${it.season}" }
            .sortedBy { it.priority }

        val summary = buildSummary(unique, total)

        return GapAnalysis(unique, stats, summary)
    }

    private fun hasCategory(wardrobe: List<ClothingItem>, category: ClothingCategory): Boolean =
        wardrobe.any { it.category == category.label }

    private fun buildSummary(suggestions: List<GapSuggestion>, total: Int): String {
        if (total == 0) return "衣橱还是空的，先拍照录入你的衣物，之后才能分析缺口。"
        if (suggestions.isEmpty()) return "衣橱配置比较完整，暂无明显缺口，继续保持～"
        return "共发现 ${suggestions.size} 处可优化，优先补充「${suggestions.first().category}」。"
    }
}
