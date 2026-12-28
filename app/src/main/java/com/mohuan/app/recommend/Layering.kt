package com.mohuan.app.recommend

import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.ClothingSubtype

/**
 * 叠穿层级判断：判断「马甲 / 羽绒马甲」这类**中间层**衣物。
 *
 * 背景（用户反馈的实际错误）：
 *  一套搭配里有 上装 + 马甲 + 羽绒服 + 下装 + 鞋子，AI 生成的试穿图把**马甲穿在了羽绒服外面**。
 *  实际生活中应该是：内搭 → 马甲 → 羽绒服（马甲是中间层，且穿马甲时里面必须有一件衣服）。
 *
 * 这个文件只负责「识别马甲」这类判断，层级规则在 OutfitEngine / HunyuanTryOn 中使用。
 */
object Layering {

    /** 判断一件衣服是不是「马甲」（马甲 / 羽绒马甲） */
    fun isVest(item: ClothingItem): Boolean {
        val s = item.subtype
        return s == ClothingSubtype.VEST.label ||
            s == ClothingSubtype.DOWN_VEST.label ||
            s.contains("马甲")
    }

    /** 判断是不是「羽绒马甲」（更厚、更保暖的那种马甲） */
    fun isDownVest(item: ClothingItem): Boolean {
        return item.subtype == ClothingSubtype.DOWN_VEST.label || item.subtype.contains("羽绒") && item.subtype.contains("马甲")
    }

    /** 马甲类（含羽绒马甲）自身保暖程度：羽绒马甲算保暖 */
    fun isWarmVest(item: ClothingItem): Boolean = isVest(item) && (isDownVest(item) || item.isWarm)
}
