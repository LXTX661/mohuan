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

        /**
         * 判断某件衣物（season 字段，可能逗号分隔多值）是否适合 target 季节。
         * 兼容旧数据：单值 "冬季"、多值 "秋季,冬季"、四季通用均正确处理。
         */
        fun matches(seasonField: String?, target: Season): Boolean {
            if (seasonField.isNullOrBlank()) return true
            val labels = seasonField.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }
            if (labels.isEmpty()) return true
            return labels.any { label ->
                val s = fromLabel(label) ?: return@any false
                s == Season.ALL_SEASON || s == target
            }
        }

        /** 判断衣物是否包含相邻季节（用于过渡期推荐），返回是否匹配 target 或 target 相邻季节 */
        fun matchesWithAdjacent(seasonField: String?, target: Season): Boolean {
            if (matches(seasonField, target)) return true
            if (seasonField.isNullOrBlank()) return true
            val labels = seasonField.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }
            val order = listOf(SPRING, SUMMER, AUTUMN, WINTER)
            val j = order.indexOf(target)
            return labels.any { label ->
                val s = fromLabel(label) ?: return@any false
                if (s == ALL_SEASON) return@any true
                val i = order.indexOf(s)
                if (i < 0 || j < 0) return@any false
                val d = kotlin.math.abs(i - j)
                d <= 1 || (i == 0 && j == 3) || (i == 3 && j == 0)
            }
        }
    }
}

/**
 * 衣物细分类型枚举（在「类别」基础上进一步细化，如毛衣、卫衣、牛仔裤等）
 *
 * 说明：类别（上装/外套/下装/连衣裙/鞋子/配饰）决定穿搭时的角色，
 * 细分类型用于更精准的推荐与展示。
 */
enum class ClothingSubtype(val label: String, val category: ClothingCategory) {
    // 上装细分
    T_SHIRT("T恤", ClothingCategory.TOP),
    SHIRT("衬衫", ClothingCategory.TOP),
    SWEATER("毛衣", ClothingCategory.TOP),
    HOODIE("卫衣", ClothingCategory.TOP),
    KNITWEAR("针织衫", ClothingCategory.TOP),
    SWEATSHIRT("长袖T恤", ClothingCategory.TOP),
    POLO("Polo衫", ClothingCategory.TOP),
    TANK("背心", ClothingCategory.TOP),
    BASE_LAYER("保暖内搭", ClothingCategory.TOP),
    VEST("马甲", ClothingCategory.TOP),
    DOWN_VEST("羽绒马甲", ClothingCategory.TOP),

    // 外套细分
    DOWN_JACKET("羽绒服", ClothingCategory.OUTERWEAR),
    COTTON_COAT("棉服", ClothingCategory.OUTERWEAR),
    WOOL_COAT("呢大衣", ClothingCategory.OUTERWEAR),
    TRENCH_COAT("风衣", ClothingCategory.OUTERWEAR),
    JACKET("夹克", ClothingCategory.OUTERWEAR),
    DENIM_JACKET("牛仔外套", ClothingCategory.OUTERWEAR),
    BLAZER("西装外套", ClothingCategory.OUTERWEAR),
    CARDIGAN("针织开衫", ClothingCategory.OUTERWEAR),

    // 下装细分
    JEANS("牛仔裤", ClothingCategory.BOTTOM),
    CASUAL_PANTS("休闲裤", ClothingCategory.BOTTOM),
    JOGGERS("卫裤", ClothingCategory.BOTTOM),
    SLACKS("西裤", ClothingCategory.BOTTOM),
    SWEATPANTS("运动裤", ClothingCategory.BOTTOM),
    CARGO_PANTS("工装裤", ClothingCategory.BOTTOM),
    SHORTS("短裤", ClothingCategory.BOTTOM),
    SKIRT("半身裙", ClothingCategory.BOTTOM),

    // 连衣裙
    LONG_DRESS("长裙", ClothingCategory.DRESS),
    SHORT_DRESS("短裙", ClothingCategory.DRESS),

    // 鞋子
    SNEAKERS("运动鞋", ClothingCategory.SHOES),
    LEATHER_SHOES("皮鞋", ClothingCategory.SHOES),
    BOOTS("靴子", ClothingCategory.SHOES),
    CASUAL_SHOES("休闲鞋", ClothingCategory.SHOES),
    SLIPPERS("凉鞋/拖鞋", ClothingCategory.SHOES),

    // 配饰
    SCARF("围巾", ClothingCategory.ACCESSORY),
    HAT("帽子", ClothingCategory.ACCESSORY),
    BAG("包", ClothingCategory.ACCESSORY),
    GLOVES("手套", ClothingCategory.ACCESSORY),

    // 未细分（兜底）
    UNSPECIFIED("未细分", ClothingCategory.ACCESSORY);

    companion object {
        fun fromLabel(label: String): ClothingSubtype? =
            entries.firstOrNull { it.label == label }

        /** 按类别返回该类别下的所有细分类型 */
        fun byCategory(category: ClothingCategory): List<ClothingSubtype> =
            entries.filter { it.category == category }

        /** 按类别标签返回细分类型列表 */
        fun byCategoryLabel(categoryLabel: String): List<ClothingSubtype> {
            val cat = ClothingCategory.fromLabel(categoryLabel) ?: return emptyList()
            return byCategory(cat)
        }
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
