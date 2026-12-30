package com.mohuan.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import org.json.JSONObject
import java.io.File

/**
 * 个人形象诊断（本地分析）：
 *
 * 1. 色彩季型：拍一张肤色照 → 取画面中心区域像素 → 转 Lab（L/a/b）
 *    → 亮度（浅/中/深）+ 色温（冷/暖，由 b 与 a 综合判断）+ 清/浊
 *    → 组合成 12 季型中的一种，并给出适合/避免的颜色。
 * 2. 体型：身高体重 + 肩/腰/臀观感选择 → 5 种体型之一 + 穿法建议。
 * 3. 脸型：视觉模型识别（见 MainViewModel）或手动选择 → 6 种脸型之一 + 领型建议。
 *
 * 结果整体存成一个 JSON（SharedPreferences），随账户同步到云端。
 */
object ImageDiagnosis {

    // ============ 色彩季型 ============

    /** 肤色的 Lab 读数（a: 红绿轴，b: 黄蓝轴，L: 亮度） */
    data class SkinRead(val L: Float, val a: Float, val b: Float, val ok: Boolean)

    /** 12 季型 */
    enum class SeasonType(val label: String, val suited: List<String>, val avoid: List<String>) {
        SPRING_LIGHT("浅春型（Light Spring）",
            listOf("奶油白", "浅杏", "蜜桃粉", "浅草绿", "浅天蓝", "浅驼"),
            listOf("纯黑", "深咖", "紫黑", "荧光绿")),
        SPRING_WARM("暖春型（Warm Spring）",
            listOf("珊瑚橙", "明黄", "草绿", "暖红", "金棕", "杏色"),
            listOf("冷灰", "宝蓝", "玫红", "冰蓝")),
        SPRING_BRIGHT("靓春型（Bright Spring）",
            listOf("亮橙", "朱红", "翠绿", "天蓝", "柠檬黄", "暖白"),
            listOf("灰调色", "土黄", "橄榄", "雾霾蓝")),
        SUMMER_LIGHT("浅夏型（Light Summer）",
            listOf("浅蓝", "淡紫", "浅粉", "雾霾蓝", "米白", "薄荷绿"),
            listOf("橙红", "土黄", "深棕", "纯黑")),
        SUMMER_COOL("冷夏型（Cool Summer）",
            listOf("蓝灰", "玫瑰紫", "冷灰", "矢车菊蓝", "松石绿", "酒红"),
            listOf("橘色", "暖黄", "驼色", "杏色")),
        SUMMER_SOFT("柔夏型（Soft Summer）",
            listOf("灰蓝", "豆沙粉", "灰绿", "藕紫", "燕麦色", "雾霾灰蓝"),
            listOf("纯黑", "高饱和红", "荧光橙", "明黄")),
        AUTUMN_SOFT("柔秋型（Soft Autumn）",
            listOf("燕麦", "卡其", "豆沙", "苔藓绿", "雾霾棕", "灰橘"),
            listOf("纯黑", "冰蓝", "玫红", "荧光绿")),
        AUTUMN_WARM("暖秋型（Warm Autumn）",
            listOf("焦糖", "驼色", "橄榄绿", "砖红", "姜黄", "深棕"),
            listOf("宝蓝", "冷紫", "荧光粉", "纯白")),
        AUTUMN_DEEP("深秋型（Deep Autumn）",
            listOf("酒红", "深绿", "深咖", "藏青", "金棕", "巧克力色"),
            listOf("浅粉", "冰蓝", "淡黄", "薰衣草紫")),
        WINTER_BRIGHT("亮冬型（Bright Winter）",
            listOf("正红", "宝蓝", "翠绿", "纯白", "纯黑", "玫红"),
            listOf("驼色", "土黄", "灰调色", "浅卡其")),
        WINTER_COOL("冷冬型（Cool Winter）",
            listOf("宝蓝", "酒红", "冷白", "纯黑", "玫红", "松石绿"),
            listOf("橘色", "暖棕", "奶油黄", "苔藓绿")),
        WINTER_DEEP("深冬型（Deep Winter）",
            listOf("纯黑", "深酒红", "墨绿", "藏青", "深紫", "深灰"),
            listOf("浅粉", "浅黄", "浅薄荷", "雾霾蓝"));
    }

    /** RGB → Lab（D65 标准白） */
    fun rgbToLab(r: Int, g: Int, b: Int): FloatArray {
        fun srgb(c: Int): Float {
            val v = c / 255f
            return if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055) / 1.055).toDouble(), 2.4).toFloat()
        }
        val rr = srgb(r); val gg = srgb(g); val bb = srgb(b)
        val x = (rr * 0.4124f + gg * 0.3576f + bb * 0.1805f) / 0.95047f
        val y = (rr * 0.2126f + gg * 0.7152f + bb * 0.0722f)
        val z = (rr * 0.0193f + gg * 0.1192f + bb * 0.9505f) / 1.08883f
        fun f(t: Float): Float = if (t > 0.008856f) Math.cbrt(t.toDouble()).toFloat() else 7.787f * t + 16f / 116f
        val fx = f(x); val fy = f(y); val fz = f(z)
        return floatArrayOf(116f * fy - 16f, 500f * (fx - fy), 200f * (fy - fz))
    }

    /**
     * 读取一张肤色照片，采样画面中心区域（脸颊/颈部通常在中间），得到平均 Lab。
     * 失败返回 ok=false。
     */
    fun analyzeSkin(imagePath: String): SkinRead {
        val bmp0 = BitmapFactory.decodeFile(imagePath) ?: return SkinRead(0f, 0f, 0f, false)
        val bmp = rotateIfNeeded(imagePath, bmp0)
        val w = bmp.width; val h = bmp.height
        if (w < 20 || h < 20) return SkinRead(0f, 0f, 0f, false)
        // 采样区域：横向 30%~70%，纵向 25%~65%（脸部到颈部上方）
        val x0 = (w * 0.30f).toInt(); val x1 = (w * 0.70f).toInt()
        val y0 = (h * 0.25f).toInt(); val y1 = (h * 0.65f).toInt()
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var n = 0
        val stepX = ((x1 - x0) / 40).coerceAtLeast(1)
        val stepY = ((y1 - y0) / 40).coerceAtLeast(1)
        var yy = y0
        while (yy < y1) {
            var xx = x0
            while (xx < x1) {
                val p = bmp.getPixel(xx, yy)
                val r = Color.red(p); val g = Color.green(p); val b = Color.blue(p)
                // 跳过明显不是肤色的像素：极亮（过曝）/极暗/太绿/太蓝
                val maxC = maxOf(r, g, b); val minC = minOf(r, g, b)
                val skinLike = r > 60 && g > 30 && b > 20 && r > g * 0.85 && r >= b * 0.9 && maxC - minC < 160
                if (skinLike) {
                    sr += r; sg += g; sb += b; n++
                }
                xx += stepX
            }
            yy += stepY
        }
        if (n < 30) return SkinRead(0f, 0f, 0f, false)
        val lab = rgbToLab((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt())
        return SkinRead(lab[0], lab[1], lab[2], true)
    }

    /** 根据肤色 Lab 判断 12 季型 */
    fun classifySeason(read: SkinRead): SeasonType {
        if (!read.ok) return SeasonType.SUMMER_SOFT
        // 亮度：浅/中/深
        val lightness = when {
            read.L >= 66f -> "浅"
            read.L >= 50f -> "中"
            else -> "深"
        }
        // 冷暖：b 越大越黄（暖），a 越大越红；用 hue 角粗略判断
        val warm = read.b > 18f || (read.b > 12f && read.a > 10f)
        // 清/浊：灰调重（a、b 都偏低且差别小）→ 柔
        val soft = read.a < 11f && read.b < 16f
        return when {
            lightness == "深" && !warm -> SeasonType.WINTER_DEEP
            lightness == "深" && warm -> SeasonType.AUTUMN_DEEP
            lightness == "浅" && !warm -> SeasonType.SUMMER_LIGHT
            lightness == "浅" && warm -> SeasonType.SPRING_LIGHT
            soft && warm -> SeasonType.AUTUMN_SOFT
            soft && !warm -> SeasonType.SUMMER_SOFT
            warm && read.L >= 60f -> SeasonType.SPRING_WARM
            warm -> SeasonType.AUTUMN_WARM
            !warm && read.L >= 56f -> SeasonType.WINTER_BRIGHT
            else -> SeasonType.WINTER_COOL
        }
    }

    private fun rotateIfNeeded(path: String, bmp: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(path)
            val deg = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
            if (deg == 0) bmp else {
                val m = Matrix().apply { postRotate(deg.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
        } catch (e: Exception) {
            bmp
        }
    }

    // ============ 体型 ============

    enum class BodyType(val label: String, val advice: String) {
        A_SHAPE("A 字型（梨形）", "臀部比肩宽：上装选亮色、有肩线或垫肩款，下装选深色/A 字裙/直筒裤，避免紧身低腰裤"),
        H_STRAIGHT("H 直筒型", "肩腰臀接近：适合制造腰线（腰带、短上衣），选修身直筒裤、收腰连衣裙"),
        X_HOURGLASS("X 沙漏型", "肩臀接近且腰细：突出腰线，选修身/收腰款，避免过于宽松的直筒廓形"),
        V_SHAPE("V 倒三角型", "肩比臀宽：上装选深色/简洁领型，下装选浅色或有装饰的阔腿裤/伞裙，平衡视觉"),
        O_ROUND("O 圆润型", "腰腹较圆：选垂坠感面料、V 领开衫、直筒或微宽松版型，避免紧绷贴身款")
    }

    /** 围度测量结果（cm），可选填；填得越多判断越准 */
    data class Measurements(
        val chest: Int = 0,
        val waist: Int = 0,
        val hip: Int = 0,
        val shoulderWidth: Int = 0
    ) {
        val complete get() = chest > 0 && waist > 0 && hip > 0
        val any get() = chest > 0 || waist > 0 || hip > 0 || shoulderWidth > 0
    }

    /**
     * 用围度比例判体型（比观感三选更准）：
     *  - 胸腰差大且腰臀比小 → X 沙漏
     *  - 腰臀比 ≥ 0.85 或胸围腰围接近 → O 圆润
     *  - 臀围 − 肩宽 ≥ 3 或 臀 > 胸 → A 梨形
     *  - 肩宽 > 臀围+3 或 胸 > 臀+2 → V 倒三角
     *  - 其余 → H 直筒
     * @return 判出的体型；围度不全（胸/腰/臀缺任一项）返回 null，让调用方退回观感三选
     */
    fun classifyBodyByMeasure(m: Measurements): BodyType? {
        if (!m.complete && !(m.waist > 0 && m.hip > 0 && m.chest > 0)) {
            // 只有腰臀也可判断（胸缺时用腰臀比 + 肩宽）
            if (m.waist <= 0 || m.hip <= 0) return null
        }
        val whr = if (m.hip > 0) m.waist.toFloat() / m.hip else 0f
        val dropChest = m.chest - m.waist
        val hipVsChest = m.hip - m.chest
        // 1) 圆润
        if (whr >= 0.86f && dropChest < 16) return BodyType.O_ROUND
        // 2) 沙漏：腰明显细（胸腰差大、腰臀比小）
        if (dropChest >= 16 && whr <= 0.80f) return BodyType.X_HOURGLASS
        // 3) A 梨形：臀比胸大
        if (hipVsChest >= 3 || (m.shoulderWidth > 0 && m.hip - m.shoulderWidth >= 3)) return BodyType.A_SHAPE
        // 4) V 倒三角：胸比臀大 / 肩很宽
        if (hipVsChest <= -3 || (m.shoulderWidth > 0 && m.shoulderWidth - m.hip >= 3)) return BodyType.V_SHAPE
        // 5) H 直筒
        return BodyType.H_STRAIGHT
    }

    /** 体型判断依据一句话（展示给用户看） */
    fun bodyReason(m: Measurements): String {
        val parts = mutableListOf<String>()
        if (m.chest > 0 && m.waist > 0) parts.add("胸腰差 ${m.chest - m.waist}cm")
        if (m.waist > 0 && m.hip > 0) parts.add("腰臀比 %.2f".format(m.waist.toFloat() / m.hip))
        if (m.hip > 0 && m.chest > 0) parts.add("臀−胸 ${m.hip - m.chest}cm")
        if (m.shoulderWidth > 0 && m.hip > 0) parts.add("肩宽−臀 ${m.shoulderWidth - m.hip}cm")
        return parts.joinToString("，")
    }

    /** 观感三选（兜底）：-1/0/1 */
    fun classifyBody(shoulder: Int, waist: Int, hip: Int): BodyType {
        // shoulder/waist/hip 取值 -1/0/1 表示「比对方窄/相同/宽」
        return when {
            shoulder > 0 && hip < 0 -> BodyType.V_SHAPE
            hip > 0 && shoulder < 0 -> BodyType.A_SHAPE
            waist < 0 && shoulder >= 0 && hip >= 0 -> BodyType.X_HOURGLASS
            waist > 0 || (shoulder == hip && waist == 0) -> BodyType.O_ROUND
            else -> BodyType.H_STRAIGHT
        }
    }

    // ============ 脸型 ============

    enum class FaceShape(val label: String, val advice: String) {
        OVAL("鹅蛋脸", "百搭脸型，大多数领型都合适"),
        ROUND("圆脸", "选 V 领、方领、Y 字领拉长脸部线条；避免高领和圆领"),
        SQUARE("方脸", "选 V 领、大圆领、斜领柔化下颌；避免方领和硬挺的窄高领"),
        LONG("长脸", "选圆领、高领、横向有装饰的领口；避免深 V 领"),
        HEART("心形脸", "选 V 领、圆领、斜领平衡额头；避免过宽的垫肩和方领"),
        DIAMOND("菱形脸", "选圆领、高领、带围巾或翻领；避免过窄的领口")
    }

    /** 领型关键词 → 适合的脸型（用于推荐打分） */
    fun collarScore(subtype: String, face: FaceShape?): Int {
        if (face == null) return 0
        val s = subtype
        val hasV = s.contains("V领") || s.contains("V 领") || s.contains("开衫") || s.contains("西装") || s.contains("衬衫")
        val hasRound = s.contains("圆领") || s.contains("高领") || s.contains("卫衣") || s.contains("T恤")
        return when (face) {
            FaceShape.OVAL -> 0
            FaceShape.ROUND, FaceShape.SQUARE -> if (hasV) 4 else 0
            FaceShape.LONG -> if (hasRound) 4 else 0
            FaceShape.HEART, FaceShape.DIAMOND -> if (hasV) 3 else 0
        }
    }

    // ============ 持久化 ============

    data class Diagnosis(
        val seasonType: String = "",
        val skinL: Float = 0f,
        val skinA: Float = 0f,
        val skinB: Float = 0f,
        val bodyType: String = "",
        val heightCm: Int = 0,
        val weightKg: Int = 0,
        /** 围度（cm）：胸围 / 腰围 / 臀围 / 肩宽，0 表示未填 */
        val chestCm: Int = 0,
        val waistCm: Int = 0,
        val hipCm: Int = 0,
        val shoulderCm: Int = 0,
        val faceShape: String = "",
        val updatedAt: Long = 0
    ) {
        val hasSeason get() = seasonType.isNotBlank()
        val hasBody get() = bodyType.isNotBlank()
        val hasFace get() = faceShape.isNotBlank()
        val any get() = hasSeason || hasBody || hasFace

        val measurements get() = Measurements(chestCm, waistCm, hipCm, shoulderCm)

        fun season(): SeasonType? = SeasonType.entries.firstOrNull { it.label == seasonType }
        fun body(): BodyType? = BodyType.entries.firstOrNull { it.label == bodyType }
        fun face(): FaceShape? = FaceShape.entries.firstOrNull { it.label == faceShape }

        /** 给 AI 增强用的「个人档案」文字描述（不包含敏感原始照片，只给结论） */
        fun profileText(): String {
            val parts = mutableListOf<String>()
            season()?.let { parts.add("色彩季型=${it.label}（适合：${it.suited.take(4).joinToString("、")}；避免：${it.avoid.take(3).joinToString("、")}）") }
            body()?.let {
                val measure = if (measurements.any) "；围度：${bodyReason(measurements)}" else ""
                parts.add("体型=${it.label}${measure}（建议：${it.advice}）")
            }
            face()?.let { parts.add("脸型=${it.label}（领型建议：${it.advice}）") }
            if (heightCm > 0 || weightKg > 0) parts.add("身高=${heightCm}cm 体重=${weightKg}kg")
            return parts.joinToString("；")
        }
    }

    private const val PREF = "image_diagnosis"
    private const val KEY = "diagnosis_json"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun load(ctx: Context): Diagnosis {
        val raw = prefs(ctx).getString(KEY, null) ?: return Diagnosis()
        return runCatching {
            val o = JSONObject(raw)
            Diagnosis(
                seasonType = o.optString("seasonType", ""),
                skinL = o.optDouble("skinL", 0.0).toFloat(),
                skinA = o.optDouble("skinA", 0.0).toFloat(),
                skinB = o.optDouble("skinB", 0.0).toFloat(),
                bodyType = o.optString("bodyType", ""),
                heightCm = o.optInt("heightCm", 0),
                weightKg = o.optInt("weightKg", 0),
                chestCm = o.optInt("chestCm", 0),
                waistCm = o.optInt("waistCm", 0),
                hipCm = o.optInt("hipCm", 0),
                shoulderCm = o.optInt("shoulderCm", 0),
                faceShape = o.optString("faceShape", ""),
                updatedAt = o.optLong("updatedAt", 0)
            )
        }.getOrDefault(Diagnosis())
    }

    fun save(ctx: Context, d: Diagnosis) {
        val o = JSONObject().apply {
            put("seasonType", d.seasonType)
            put("skinL", d.skinL.toDouble())
            put("skinA", d.skinA.toDouble())
            put("skinB", d.skinB.toDouble())
            put("bodyType", d.bodyType)
            put("heightCm", d.heightCm)
            put("weightKg", d.weightKg)
            put("chestCm", d.chestCm)
            put("waistCm", d.waistCm)
            put("hipCm", d.hipCm)
            put("shoulderCm", d.shoulderCm)
            put("faceShape", d.faceShape)
            put("updatedAt", d.updatedAt)
        }
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    fun toJson(d: Diagnosis): JSONObject = JSONObject().apply {
        put("seasonType", d.seasonType)
        put("skinL", d.skinL.toDouble())
        put("skinA", d.skinA.toDouble())
        put("skinB", d.skinB.toDouble())
        put("bodyType", d.bodyType)
        put("heightCm", d.heightCm)
        put("weightKg", d.weightKg)
        put("chestCm", d.chestCm)
        put("waistCm", d.waistCm)
        put("hipCm", d.hipCm)
        put("shoulderCm", d.shoulderCm)
        put("faceShape", d.faceShape)
        put("updatedAt", d.updatedAt)
    }

    fun fromJson(o: JSONObject): Diagnosis = Diagnosis(
        seasonType = o.optString("seasonType", ""),
        skinL = o.optDouble("skinL", 0.0).toFloat(),
        skinA = o.optDouble("skinA", 0.0).toFloat(),
        skinB = o.optDouble("skinB", 0.0).toFloat(),
        bodyType = o.optString("bodyType", ""),
        heightCm = o.optInt("heightCm", 0),
        weightKg = o.optInt("weightKg", 0),
        chestCm = o.optInt("chestCm", 0),
        waistCm = o.optInt("waistCm", 0),
        hipCm = o.optInt("hipCm", 0),
        shoulderCm = o.optInt("shoulderCm", 0),
        faceShape = o.optString("faceShape", ""),
        updatedAt = o.optLong("updatedAt", 0)
    )

    /** 把本地照片复制到诊断目录（肤色照留作记录，也随账户同步） */
    fun savePhoto(ctx: Context, srcPath: String): String {
        val dir = File(ctx.filesDir, "diagnosis_photos")
        if (!dir.exists()) dir.mkdirs()
        val dst = File(dir, "skin_${System.currentTimeMillis()}.jpg")
        runCatching { File(srcPath).copyTo(dst, overwrite = true) }
        return dst.absolutePath
    }
}
