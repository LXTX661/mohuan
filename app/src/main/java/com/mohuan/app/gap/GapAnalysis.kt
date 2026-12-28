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
    val summary: String,
    /** 本次分析针对的季节（当前季节） */
    val season: String = "",
    /** 当前季节的衣物数量 */
    val seasonItemCount: Int = 0
)

data class GapSuggestion(
    val category: String,
    val season: String,
    val reason: String,
    val priority: Int,  // 1=高 2=中 3=低
    /** 建议补充的具体单品/细分类型（如「羽绒服」「针织衫」「黑色裤子」） */
    val items: List<String> = emptyList(),
    /** 建议补充的颜色（如「黑色/白色/灰色」） */
    val colors: List<String> = emptyList(),
    /** 建议补充的款式/风格（如「休闲」「通勤」「简约」） */
    val styles: List<String> = emptyList()
)
