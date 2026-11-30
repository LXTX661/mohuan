package com.mohuan.app.vision

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.Season

/**
 * 本地启发式识别（离线兜底）
 *
 * 说明：真正的 AI 视觉识别需要云端模型，此处提供一套基于常识的离线兜底，
 * 仅在无法调用云端时给出「中性」默认建议，避免误导用户。
 * 识别结果仅作为预填，用户可在录入界面手动修正。
 */
class LocalHeuristicRecognizer : ClothingRecognizer {

    override suspend fun recognize(imagePath: String): RecognitionResult? {
        // 离线无视觉能力，返回中性默认：交由用户手动选择
        return RecognitionResult(
            category = ClothingCategory.TOP,
            season = Season.ALL_SEASON,
            color = ClothingColor.UNKNOWN,
            thickness = "适中",
            confidence = 0f
        )
    }
}
