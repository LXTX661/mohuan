package com.mohuan.app.ai

import android.util.Base64
import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.ClothingSubtype
import com.mohuan.app.data.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * 拍照识别结果（AI 识别衣物的结构化字段）。
 */
data class RecognizedClothing(
    /** 类别标签，如「上装」；识别失败或无法归类时为空串 */
    val category: String = "",
    /** 细分类型标签，如「毛衣」；未识别为空串 */
    val subtype: String = "",
    /** 颜色标签，如「黑色」；未识别为「未识别」 */
    val color: String = "",
    /** 厚度：薄 / 适中 / 厚 / 加厚 */
    val thickness: String = "",
    /** 是否保暖 */
    val isWarm: Boolean = false,
    /** 季节标签集合，如 ["秋季","冬季"] */
    val seasons: List<String> = emptyList(),
    /** 风格标签集合，如 ["休闲","简约"] */
    val styleTags: List<String> = emptyList()
)

/**
 * 衣物拍照识别器：调用混元 hy4-flash 的图片理解能力，
 * 从衣物照片中识别类别、细分类型、颜色、厚度、保暖、季节、风格。
 *
 * 容错：识别失败返回 null（UI 回退为手动填写，不阻塞）。
 */
class ClothingRecognizer {

    private val client = HunyuanClient()

    private val systemPrompt = """
        你是一位专业的衣物识别助手。用户会发给你一张衣物照片，请你识别这件衣物的属性。
        请严格按照下面给出的枚举值输出（不要自己编造新的取值），并只输出一个 JSON 对象，不要输出任何其他文字或解释。

        字段与取值规范：
        - category（类别，四选一）：上装 / 外套 / 下装 / 连衣裙 / 鞋子 / 配饰
        - subtype（细分类型）：从你识别的类别对应的细分里选一个最接近的；若无法细分则留空字符串
        - color（颜色，从下面选一个）：黑色 / 白色 / 灰色 / 红色 / 粉色 / 橙色 / 黄色 / 绿色 / 蓝色 / 紫色 / 棕色 / 米色 / 卡其色 / 牛仔蓝 / 花色/多色 / 未识别
        - thickness（厚度，四选一）：薄 / 适中 / 厚 / 加厚
        - isWarm（是否保暖，true/false）：羽绒服、棉服、厚毛衣、加绒卫衣等判 true
        - seasons（季节数组，可多选，取值：春季 / 夏季 / 秋季 / 冬季；四季都能穿的用 ["春季","夏季","秋季","冬季"]）
        - styleTags（风格标签数组，可多选，从下面选）：休闲 / 通勤 / 商务 / 运动 / 街头 / 复古 / 甜美 / 优雅 / 简约 / 潮流 / 学院 / 度假 / 民族风 / 户外 / 正装

        各分类可选的细分类型：
        上装：T恤 / 衬衫 / 毛衣 / 卫衣 / 针织衫 / 长袖T恤 / Polo衫 / 背心 / 保暖内搭 / 马甲 / 羽绒马甲
        外套：羽绒服 / 棉服 / 呢大衣 / 风衣 / 夹克 / 牛仔外套 / 西装外套 / 针织开衫
        下装：牛仔裤 / 休闲裤 / 卫裤 / 西裤 / 运动裤 / 工装裤 / 短裤 / 半身裙
        连衣裙：长裙 / 短裙
        鞋子：运动鞋 / 皮鞋 / 靴子 / 休闲鞋 / 凉鞋/拖鞋
        配饰：围巾 / 帽子 / 包 / 手套

        输出示例：
        {"category":"上装","subtype":"毛衣","color":"米色","thickness":"厚","isWarm":true,"seasons":["秋季","冬季"],"styleTags":["休闲","简约"]}
    """.trimIndent()

    /**
     * 识别本地图片路径对应的衣物。
     *
     * @param imagePath 本地图片绝对路径
     * @return 识别结果；失败返回 null
     */
    suspend fun recognize(imagePath: String): RecognizedClothing? = withContext(Dispatchers.IO) {
        try {
            val file = File(imagePath)
            if (!file.exists()) return@withContext null

            // 读取图片字节并转 Base64
            val bytes = file.readBytes()
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val mime = mimeOf(imagePath)

            val userText = "请识别下面这张衣物照片的属性，并按要求输出 JSON。"
            val reply = client.chatWithImage(systemPrompt, userText, base64, mime)
                ?: return@withContext null

            parse(reply)
        } catch (e: Exception) {
            null
        }
    }

    /** 根据扩展名推断 MIME 类型 */
    private fun mimeOf(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
    }

    /** 解析 AI 返回的 JSON，并校验/规整枚举值 */
    private fun parse(reply: String): RecognizedClothing? {
        return try {
            val cleaned = reply
                .replace(Regex("```[a-zA-Z]*"), "")
                .replace("```", "")
                .trim()
                .let { s ->
                    val start = s.indexOf('{')
                    val end = s.lastIndexOf('}')
                    if (start >= 0 && end > start) s.substring(start, end + 1) else s
                }
            val o = JSONObject(cleaned)

            // 校验类别
            val category = o.optString("category", "")
            if (ClothingCategory.fromLabel(category) == null) return null

            // 校验细分类型（必须在对应类别下，否则清空）
            val subtype = o.optString("subtype", "")
            val validSubtype = ClothingSubtype.fromLabel(subtype)?.let {
                if (it.category.label == category) subtype else ""
            } ?: ""

            // 校验颜色
            val color = o.optString("color", "未识别")
            val validColor = if (ClothingColor.fromLabel(color) != null) color else "未识别"

            // 校验厚度
            val thickness = o.optString("thickness", "适中")
            val validThickness = if (thickness in setOf("薄", "适中", "厚", "加厚")) thickness else "适中"

            val isWarm = o.optBoolean("isWarm", false)

            // 校验季节
            val seasons = mutableListOf<String>()
            val seasonArr = o.optJSONArray("seasons")
            if (seasonArr != null) {
                for (i in 0 until seasonArr.length()) {
                    val s = seasonArr.optString(i)
                    if (Season.fromLabel(s) != null && s != Season.ALL_SEASON.label) seasons.add(s)
                }
            }

            // 风格标签（仅保留预设里的）
            val presets = com.mohuan.app.data.StylePresets.STYLE_PRESETS.toSet()
            val styleTags = mutableListOf<String>()
            val styleArr = o.optJSONArray("styleTags")
            if (styleArr != null) {
                for (i in 0 until styleArr.length()) {
                    val s = styleArr.optString(i).trim()
                    if (s.isNotEmpty() && s in presets) styleTags.add(s)
                }
            }

            RecognizedClothing(
                category = category,
                subtype = validSubtype,
                color = validColor,
                thickness = validThickness,
                isWarm = isWarm,
                seasons = seasons,
                styleTags = styleTags
            )
        } catch (e: Exception) {
            null
        }
    }
}
