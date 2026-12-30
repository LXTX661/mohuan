package com.mohuan.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 衣物实体
 */
@Entity(tableName = "clothing_items")
data class ClothingItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** 照片本地路径 */
    val photoPath: String,
    /** 类别：上装/外套/下装/连衣裙/鞋子/配饰 */
    val category: String,
    /** 季节：可多选，逗号分隔，如 "秋季,冬季"（旧数据为单值，如 "冬季"） */
    val season: String,
    /** 细分类型：毛衣/卫衣/牛仔裤等（未细分时为空串或"未细分"） */
    val subtype: String = "",
    /** 主色 */
    val color: String = "未识别",
    /** 材质/厚度：厚/适中/薄 */
    val thickness: String = "适中",
    /** 是否防寒保暖（如羽绒服、棉服） */
    val isWarm: Boolean = false,
    /** 是否防水/适合雨天 */
    val isWaterproof: Boolean = false,
    /** 风格标签（逗号分隔，如 休闲,正式） */
    val styleTags: String = "",
    /** 备注 */
    val note: String = "",
    /** 是否 AI 识别所得 */
    val aiRecognized: Boolean = false,
    /** 添加时间戳 */
    val createdAt: Long = System.currentTimeMillis(),
    /** 云端记录 id（0 表示尚未同步到云端） */
    val cloudId: Long = 0,
    /** 本地已修改、尚未同步到云端（已上传的衣物被编辑后置 true，单独/批量上传成功后置 false） */
    val dirty: Boolean = false,
    /** 「暂不推荐」：开启后穿搭推荐暂时不搭配这件衣物（衣橱里仍保留，随时可恢复） */
    val excluded: Boolean = false,
    /** 价格（元），用于计算单次穿着成本 cost-per-wear；0 表示未填写 */
    val price: Double = 0.0
)
