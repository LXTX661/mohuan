package com.mohuan.app.data

/**
 * 类别归一化工具：
 * 旧版本/云端存量数据里「鞋子」可能被历史版本错误归到别的类别（如「上装」「配饰」），
 * 导致衣橱左侧分类里「鞋子」数量为 0（用户反馈：衣橱分类中没有鞋子类）。
 * 这里按细分类型（运动鞋/皮鞋/靴子/休闲鞋/凉鞋/拖鞋）兜底，判断一件衣物实际属于哪一类。
 */
object CategoryUtil {

    /** 细分为鞋子类的 subtype 集合 */
    private val SHOE_SUBTYPES = setOf(
        ClothingSubtype.SNEAKERS.label,
        ClothingSubtype.LEATHER_SHOES.label,
        ClothingSubtype.BOOTS.label,
        ClothingSubtype.CASUAL_SHOES.label,
        ClothingSubtype.SLIPPERS.label
    )

    /** 细分为配饰类的 subtype 集合（伞/包/帽等） */
    private val ACCESSORY_SUBTYPES = setOf(
        ClothingSubtype.SCARF.label,
        ClothingSubtype.HAT.label,
        ClothingSubtype.BAG.label,
        ClothingSubtype.GLOVES.label
    )

    /**
     * 判断这件衣物「实际属于」哪个类别：
     * 1. 优先看 subtype 名称：运动鞋/皮鞋/靴子/休闲鞋/凉鞋拖鞋 → 鞋子；
     * 2. 否则用 category；若 category 不是合法类别，再按 subtype 反查；
     * 3. 都判断不了就返回原 category。
     */
    fun effectiveCategory(item: ClothingItem): String {
        val sub = item.subtype.trim()
        if (sub.isNotEmpty() && sub in SHOE_SUBTYPES) return ClothingCategory.SHOES.label
        if (sub.isNotEmpty() && sub in ACCESSORY_SUBTYPES) return ClothingCategory.ACCESSORY.label
        // subtype 能反查类别时，以 subtype 为准（修复历史错分类）
        ClothingSubtype.fromLabel(sub)?.let { return it.category.label }
        // 最后按衣物自带的 category
        val cat = item.category.trim()
        if (ClothingCategory.fromLabel(cat) != null) return cat
        // 名称里含「鞋」也算鞋子
        if (cat.contains("鞋")) return ClothingCategory.SHOES.label
        return cat
    }
}
