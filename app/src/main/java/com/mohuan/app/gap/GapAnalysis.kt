package com.mohuan.app.gap

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.Season

/**
 * 衣橱缺口分析结果
 */
data class GapAnalysis(
    /** 缺失的单品建议 */
    val missingItems: List<GapSuggestion>,
    /** 现有衣物统计 */
    val stats: Map<String, Int>,
    /** 总体建议 */
    val summary: String
)

data class GapSuggestion(
    val category: String,
    val season: String,
    val reason: String,
    val priority: Int  // 1=高 2=中 3=低
)
