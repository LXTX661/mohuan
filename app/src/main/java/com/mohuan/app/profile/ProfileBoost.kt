package com.mohuan.app.profile

import com.mohuan.app.data.ClothingItem
import com.mohuan.app.recommend.Outfit
import com.mohuan.app.recommend.OutfitRecommendation

/**
 * 把「个人形象诊断」结果作用到推荐结果上（保守加分，不淘汰）：
 *
 * - 色彩季型：衣物颜色命中「适合色」+6 分；命中「避免色」-5 分；
 * - 脸型：上装/外套的领型合适 +4 分；
 * - 体型：同类别里优先选适合版型（简单关键词匹配：宽松/修身/A字/V领等）。
 *
 * 所有加分都只在「有诊断」时生效，未诊断 = 完全走原逻辑。
 */
object ProfileBoost {

    fun apply(rec: OutfitRecommendation, d: ImageDiagnosis.Diagnosis): OutfitRecommendation {
        if (!d.any || rec.outfits.isEmpty()) return rec
        val season = d.season()
        val face = d.face()
        val body = d.body()
        val rewritten = rec.outfits.map { o ->
            val delta = scoreOutfit(o, season, face, body)
            if (delta == 0) o
            else o.copy(
                score = (o.score + delta).coerceIn(0, 100),
                tags = if (delta > 0) (o.tags + "契合你的颜值").distinct() else o.tags
            )
        }.sortedByDescending { it.score }
        return rec.copy(outfits = rewritten)
    }

    private fun scoreOutfit(
        o: Outfit,
        season: ImageDiagnosis.SeasonType?,
        face: ImageDiagnosis.FaceShape?,
        body: ImageDiagnosis.BodyType?
    ): Int {
        val items = o.items
        if (items.isEmpty()) return 0
        var delta = 0
        if (season != null) {
            for (it in items) {
                delta += colorDelta(it.color, season)
            }
        }
        if (face != null) {
            items.filter { it.category == "上装" || it.category == "外套" }
                .maxOfOrNull { ImageDiagnosis.collarScore(it.subtype, face) }?.let { delta += it }
        }
        if (body != null) {
            delta += bodyBonus(items, body)
        }
        return delta.coerceIn(-10, 12)
    }

    private fun colorDelta(color: String, season: ImageDiagnosis.SeasonType): Int {
        if (color.isBlank() || color == "未识别") return 0
        // 适合色：颜色标签里包含适合色的关键词 → 加分
        val suited = season.suited.any { it == color || color.contains(it) || it.contains(color) }
        val avoid = season.avoid.any { it == color || color.contains(it) || it.contains(color) }
        return when {
            suited -> 6
            avoid -> -5
            else -> 0
        }
    }

    private fun bodyBonus(items: List<ClothingItem>, body: ImageDiagnosis.BodyType): Int {
        // 简单规则：找与体型相关的版型关键词命中
        fun match(list: List<ClothingItem>, kws: List<String>): Int =
            list.count { it -> kws.any { kw -> it.subtype.contains(kw) || it.styleTags.contains(kw) || it.note.contains(kw) } }
        val tops = items.filter { it.category == "上装" || it.category == "外套" }
        val bottoms = items.filter { it.category == "下装" || it.category == "连衣裙" }
        return when (body) {
            ImageDiagnosis.BodyType.A_SHAPE -> match(tops, listOf("垫肩", "泡泡袖", "亮色", "收腰")) * 2 + match(bottoms, listOf("直筒", "A字", "A 字", "阔腿")) * 2
            ImageDiagnosis.BodyType.V_SHAPE -> match(tops, listOf("V领", "V 领", "简洁", "深色")) * 2 + match(bottoms, listOf("阔腿", "伞裙", "A字", "A 字")) * 2
            ImageDiagnosis.BodyType.X_HOURGLASS -> match(bottoms, listOf("收腰", "腰带", "高腰", "半身裙")) * 2 + match(tops, listOf("修身", "收腰")) * 2
            ImageDiagnosis.BodyType.O_ROUND -> match(tops, listOf("V领", "V 领", "开衫", "直筒", "垂坠")) * 2
            ImageDiagnosis.BodyType.H_STRAIGHT -> match(bottoms, listOf("收腰", "高腰", "腰带")) * 2 + match(tops, listOf("短款", "收腰")) * 2
        }
    }
}
