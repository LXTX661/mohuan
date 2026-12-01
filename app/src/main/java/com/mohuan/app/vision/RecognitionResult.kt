package com.mohuan.app.vision

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.Season

/**
 * 衣物识别结果
 */
data class RecognitionResult(
    val category: ClothingCategory,
    val season: Season,
    val color: ClothingColor,
    val thickness: String = "适中",
    val isWarm: Boolean = false,
    val isWaterproof: Boolean = false,
    /** 识别出的风格标签列表（如 ["休闲","通勤"]） */
    val styleTags: List<String> = emptyList(),
    val confidence: Float = 0f
)
