package com.mohuan.app.vision

import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.Season

/**
 * 衣物识别服务接口
 *
 * 实现：
 *  - [CloudVisionRecognizer]：调用云端视觉大模型（智谱 GLM-4V-Flash 免费 / 通义 Qwen-VL），
 *    真正识别衣物的类别、颜色、季节。
 *  - [LocalHeuristicRecognizer]：离线兜底，无识别能力，返回中性默认。
 */
interface ClothingRecognizer {
    suspend fun recognize(imagePath: String): RecognitionResult?
}
