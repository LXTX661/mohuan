package com.mohuan.app.data

/**
 * 衣物类别枚举
 */
enum class ClothingCategory(val label: String) {
    TOP("上装"),          // T恤、衬衫、毛衣等
    OUTERWEAR("外套"),    // 羽绒服、大衣、夹克等
    BOTTOM("下装"),       // 裤子、裙子、短裤等
    DRESS("连衣裙"),       // 连体裙装
    SHOES("鞋子"),        // 鞋类
    ACCESSORY("配饰");    // 帽子、围巾、包等

    companion object {
        fun fromLabel(label: String): ClothingCategory? =
            entries.firstOrNull { it.label == label }
    }
}

/**
 * 季节枚举
 */
enum class Season(val label: String) {
    SPRING("春季"),
    SUMMER("夏季"),
    AUTUMN("秋季"),
    WINTER("冬季"),
    ALL_SEASON("四季通用");

    companion object {
        fun fromLabel(label: String): Season? =
            entries.firstOrNull { it.label == label }
    }
}

/**
 * 颜色枚举（识别与推荐常用）
 */
enum class ClothingColor(val label: String) {
    BLACK("黑色"),
    WHITE("白色"),
    GRAY("灰色"),
    RED("红色"),
    PINK("粉色"),
    ORANGE("橙色"),
    YELLOW("黄色"),
    GREEN("绿色"),
    BLUE("蓝色"),
    PURPLE("紫色"),
    BROWN("棕色"),
    BEIGE("米色"),
    KHAKI("卡其色"),
    DENIM("牛仔蓝"),
    MULTI("花色/多色"),
    UNKNOWN("未识别");

    companion object {
        fun fromLabel(label: String): ClothingColor? =
            entries.firstOrNull { it.label == label }
    }
}
