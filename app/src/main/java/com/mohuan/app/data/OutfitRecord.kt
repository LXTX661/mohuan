package com.mohuan.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 穿着记录：用户在穿搭推荐里点「今天穿这套」时写入一条。
 * 用于统计衣橱衣物的闲置率（从未穿过 / 超过 N 天未穿）。
 */
@Entity(tableName = "wear_records")
data class OutfitRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** 这次穿的衣物 id，逗号分隔，如 "3,7,12" */
    val itemIds: String,
    /** 穿着日期 yyyy-MM-dd */
    val date: String,
    /** 写下记录的时间戳 */
    val createdAt: Long = System.currentTimeMillis(),
    /** 搭配名称（可选展示） */
    val outfitName: String = ""
) {
    fun idList(): List<Long> =
        itemIds.split(",").mapNotNull { it.trim().toLongOrNull() }
}

/**
 * 计划购买清单：截图试同款 / 试穿后「想买」加入，可附备注（在哪看到的）、衣物截图、试穿图。
 */
@Entity(tableName = "wish_list")
data class WishItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** 从截图上识别出的单品名称，如「白色针织开衫」「黑色西裤」 */
    val name: String = "",
    /** 类别：上装/外套/下装/连衣裙/鞋子/配饰 */
    val category: String = "",
    /** 细分类型 */
    val subtype: String = "",
    /** 颜色 */
    val color: String = "",
    /** 备注：哪个网站/店铺/线下拍的 */
    val note: String = "",
    /** 截图上截取出的该单品图片（本地路径） */
    val photoPath: String = "",
    /** 试穿效果图（本地路径） */
    val tryOnPath: String = "",
    /** 是否已购 */
    val purchased: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
