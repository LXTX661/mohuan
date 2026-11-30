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
    val tags: List<String>
) {
    /** 组成这套穿搭的所有衣物 */
    val items: List<ClothingItem>
        get() = listOfNotNull(top, outerwear, bottom, dress, shoes, accessory)
}
