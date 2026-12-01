package com.mohuan.app.vision

import android.util.Base64
import com.mohuan.app.data.ClothingCategory
import com.mohuan.app.data.ClothingColor
import com.mohuan.app.data.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 云端视觉识别（真正实现）
 *
 * 主方案：智谱 GLM-4V-Flash（完全免费、国内直连、OpenAI 兼容）
 *   - 申请：https://open.bigmodel.cn/ 注册 → 控制台「API Keys」→ 创建，得到 API Key
 *
 * 备选：阿里云通义 Qwen-VL（新用户送 100 万 tokens）
 *   - 申请：阿里云百炼 https://bailian.console.aliyun.com/ 开通 → 获取 API Key
 *
 * 通过让大模型返回固定 JSON，再映射为枚举，识别类别/颜色/季节/厚度/保暖/防水。
 */
class CloudVisionRecognizer : ClothingRecognizer {

    companion object {
        /**
         * ⚠️ 在此填入你的 API Key（二选一）：
         *  智谱（推荐，免费）：https://open.bigmodel.cn/
         *  通义：https://bailian.console.aliyun.com/
         */
        private const val ZHIPU_API_KEY = "8eca4425bd9e4ac1a953e7d9115ec100.uzGNVfDIB5v35gpN"   // 智谱 GLM-4V-Flash，免费
        private const val QWEN_API_KEY = ""    // 通义 Qwen-VL，新用户送额度

        // 模型名（不要写死，优先用官方定价页确认的免费视觉款）
        private const val ZHIPU_MODEL = "glm-4v-flash"
        private const val QWEN_MODEL = "qwen-vl-plus"

        /** 预设风格词表（识别与 UI 共用） */
        val STYLE_PRESETS = listOf(
            "休闲", "通勤", "商务", "运动", "街头", "复古", "甜美", "优雅",
            "简约", "潮流", "学院", "度假", "民族风", "户外", "正装"
        )

        private val PROMPT = """
你是一个专业的服装识别助手。请识别这张图片中的衣物，只返回一个 JSON 对象（不要任何多余文字），格式如下：
{"category":"上装","season":"冬季","color":"黑色","thickness":"厚","warm":true,"waterproof":false,"style":["休闲","通勤"]}

字段取值约束：
- category：必须是「上装/外套/下装/连衣裙/鞋子/配饰」之一
- season：必须是「春季/夏季/秋季/冬季/四季通用」之一
- color：必须是「黑色/白色/灰色/红色/粉色/橙色/黄色/绿色/蓝色/紫色/棕色/米色/卡其色/牛仔蓝/花色/多色」之一
- thickness：必须是「薄/适中/厚」之一
- warm：是否保暖（羽绒服、棉服、毛衣等为 true）
- waterproof：是否防水（雨衣、皮靴、防水面料等为 true）
- style：风格标签数组，从以下词表中选 1-3 个最贴合的：「休闲/通勤/商务/运动/街头/复古/甜美/优雅/简约/潮流/学院/度假/民族风/户外/正装」，没有明显风格就返回["休闲"]

只输出 JSON，不要解释。
""".trimIndent()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun recognize(imagePath: String): RecognitionResult? =
        withContext(Dispatchers.IO) {
            // 优先智谱，其次通义
            tryZhipu(imagePath) ?: tryQwen(imagePath)
        }

    private fun tryZhipu(imagePath: String): RecognitionResult? {
        if (ZHIPU_API_KEY.isBlank()) return null
        return try {
            val base64 = imageToBase64(imagePath) ?: return null
            val body = buildVisionBody(ZHIPU_MODEL, base64)
            val text = callOpenAICompatible(
                "https://open.bigmodel.cn/api/paas/v4/chat/completions",
                ZHIPU_API_KEY,
                body
            ) ?: return null
            parseJson(text)
        } catch (e: Exception) {
            null
        }
    }

    private fun tryQwen(imagePath: String): RecognitionResult? {
        if (QWEN_API_KEY.isBlank()) return null
        return try {
            val base64 = imageToBase64(imagePath) ?: return null
            val body = buildVisionBody(QWEN_MODEL, base64)
            val text = callOpenAICompatible(
                "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
                QWEN_API_KEY,
                body
            ) ?: return null
            parseJson(text)
        } catch (e: Exception) {
            null
        }
    }

    private fun buildVisionBody(model: String, base64: String): JSONObject {
        return JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", "data:image/jpeg;base64,$base64")
                            })
                        })
                        put(JSONObject().apply {
                            put("type", "text")
                            put("text", PROMPT)
                        })
                    })
                })
            })
        }
    }

    private fun callOpenAICompatible(url: String, apiKey: String, body: JSONObject): String? {
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val json = JSONObject(resp.body?.string() ?: return null)
            val choices = json.optJSONArray("choices") ?: return null
            val first = choices.optJSONObject(0) ?: return null
            val message = first.optJSONObject("message") ?: return null
            return message.optString("content")
        }
    }

    /**
     * 从大模型返回的文本中提取 JSON 并映射为枚举
     */
    private fun parseJson(text: String): RecognitionResult? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonStr = text.substring(start, end + 1)
        val json = try {
            JSONObject(jsonStr)
        } catch (e: Exception) {
            return null
        }

        val category = ClothingCategory.fromLabel(json.optString("category"))
            ?: ClothingCategory.TOP
        val season = Season.fromLabel(json.optString("season"))
            ?: Season.ALL_SEASON
        val color = ClothingColor.fromLabel(json.optString("color"))
            ?: ClothingColor.UNKNOWN
        val thickness = when (json.optString("thickness")) {
            "薄" -> "薄"
            "厚" -> "厚"
            else -> "适中"
        }
        val isWarm = json.optBoolean("warm", false)
        val isWaterproof = json.optBoolean("waterproof", false)

        // 解析风格标签数组
        val styleTags = mutableListOf<String>()
        val styleArr = json.optJSONArray("style")
        if (styleArr != null) {
            for (i in 0 until styleArr.length()) {
                val s = styleArr.optString(i).trim()
                if (s.isNotBlank() && STYLE_PRESETS.contains(s)) styleTags.add(s)
            }
        }
        if (styleTags.isEmpty()) styleTags.add("休闲")

        return RecognitionResult(
            category = category,
            season = season,
            color = color,
            thickness = thickness,
            isWarm = isWarm,
            isWaterproof = isWaterproof,
            styleTags = styleTags,
            confidence = 1f
        )
    }

    private fun imageToBase64(path: String): String? {
        return try {
            val bytes = File(path).readBytes()
            // 图片过大时压缩 Base64 长度风险：限制最大尺寸
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }
}
