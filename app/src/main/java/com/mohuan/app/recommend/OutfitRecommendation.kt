package com.mohuan.app.recommend

import com.mohuan.app.data.ClothingItem

/**
 * 穿搭推荐结果
 */
data class OutfitRecommendation(
    val outfits: List<Outfit>,
    val tips: List<String>,
    val weatherSummary: String
)

data class Outfit(
    val name: String,
    val top: ClothingItem?,
    val outerwear: ClothingItem?,
    val bottom: ClothingItem?,
    val dress: ClothingItem?,
    val shoes: ClothingItem?,
    val accessory: ClothingItem?,
    val reason: String,
    val tags: List<String>,
    /** 内搭（冬季叠穿用，如保暖内搭/毛衣打底） */
    val inner: ClothingItem? = null,
    /** 搭配评分（0-100，越高越协调） */
    val score: Int = 0,
    /** 这套搭配的风格（如「休闲简约」「通勤知性」） */
    val style: String = "",
    /** 这套搭配适合的场景（可多个，如「上班通勤」「周末逛街」「约会」） */
    val scenes: List<String> = emptyList(),
    /**
     * 中间层马甲（羽绒马甲等）：穿在内搭/上装之外、外套之内。
     * 层级顺序：内搭 inner → 上装 top → 中间层 vest → 外套 outerwear。
     * 若存在马甲，马甲一定要穿在最里层（内搭）之上、外套之下，绝不能套在外套外面。
     */
    val vest: ClothingItem? = null
) {
    /** 组成这套穿搭的所有衣物（按穿搭层级从里到外排列：内搭→上装→马甲→外套→下装→鞋→配饰） */
    val items: List<ClothingItem>
        get() = listOfNotNull(inner, top, vest, outerwear, bottom, dress, shoes, accessory)
}
