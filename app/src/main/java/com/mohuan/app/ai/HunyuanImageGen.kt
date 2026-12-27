package com.mohuan.app.ai

import android.util.Base64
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
 * 腾讯云混元「图生图」客户端（Hy-Image-3.5）。
 *
 * 用途：用户拍的照片不够好看时，把原图作为参考图，让混元生成多张
 * 更清晰、背景干净、更好看的「同款衣物」图，供用户选择替换。
 *
 * 接口（TokenHub，OpenAI 兼容协议）：
 * POST https://tokenhub.tencentmaas.com/v1/wand/hunyuan-image/generation
 *   model = "hy-image-v3.5", task_type = "image2image", generation_mode = "single_non_local_edit"
 *   messages[0].content = [ {image_url(参考图 base64)}, {text(美化指令)} ]
 * 返回：choices[0].delta.image.url
 *
 * 注意：带参考图（image_url）时必须用单图「编辑」模式：
 *   - single_non_local_edit：参考生成（保留主体、整体改画风/背景/构图）——本项目用它做「同款美化」
 *   - single_local_edit：局部编辑（只改局部，其余不动）
 *   不能用 single_realistic / single_non_realistic（那是 text2image 专用，不接受图片输入，
 *   会报 "The selected generation_mode does not support image input"）
 */
class HunyuanImageGen {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 生成「同款衣物」美化图。
     *
     * 美化目标（升级版）：
     *  - 修复：去褶皱/折痕、补拍摄被遮挡遗漏的部位、去灰尘毛球污渍、扶正歪斜、提升质感清晰度
     *  - 背景：换成干净纯白/浅色背景，光线均匀
     *  - 红线：绝不改变衣物原本的颜色、款式、版型、材质、图案、纽扣/拉链/口袋等细节
     *
     * 实现要点：
     *  - 用 skip_llm 模式自己写 recaption（生成描述），避免模型把「颜色款式不变」这条
     *    核心要求改写弱化，确保修复指令被完整执行
     *  - resize_max_pixels 提到 2K 档，尽量保留原图衣物细节
     *
     * @param imagePath  原图本地路径（用户自拍）
     * @param category   衣物类别（用于美化指令）
     * @param color      衣物颜色
     * @param count      期望生成张数（1~4）
     * @param saveDir    生成的图片保存目录；为 null 时下载到系统临时目录
     * @param subtype    细分类型（可选，如牛仔裤/羽绒服，用于更精准的指令）
     * @param thickness  厚度（可选）
     * @return 成功返回生成的图片本地路径列表（已下载转存到本地）；失败返回空列表
     */
    suspend fun generate(
        imagePath: String,
        category: String,
        color: String,
        count: Int = 3,
        saveDir: File? = null,
        subtype: String = "",
        thickness: String = ""
    ): List<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(imagePath)
            if (!file.exists()) {
                lastError = "原图文件不存在，请重新拍照或选择图片"
                return@withContext emptyList()
            }

            val bytes = file.readBytes()
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val mime = mimeOf(imagePath)

            // 生成指令：强修复 + 严格保持颜色款式不变
            val colorText = if (color.isNotBlank() && color != "未识别") color else ""
            val itemDesc = buildString {
                if (colorText.isNotBlank()) append(colorText)
                if (subtype.isNotBlank() && subtype != "未细分") append(subtype)
                append(category.ifBlank { "衣物" })
            }
            // 不同品类用不同的修复措辞（鞋子没有领口/袖口，硬写会误导模型）
            val isShoes = category.contains("鞋")
            val isAccessory = category.contains("配饰")
            val repair = when {
                isShoes -> "【必须修复】去除鞋面上的褶皱、折痕和压痕，让鞋型挺括、轮廓完整；" +
                    "补全拍摄时被遮挡或看不清的部位（鞋头、鞋跟、鞋带、鞋口），让左右对称完整；" +
                    "去除鞋面污渍、灰尘、泥点和杂物；摆正歪斜的鞋子，鞋头对齐、干净整洁；" +
                    "增强鞋面材质、缝线、鞋带、鞋底纹理的清晰度与细节。"
                isAccessory -> "【必须修复】去除褶皱、折痕、压痕；补全被遮挡的部位；去除灰尘、毛球、污渍、杂物；" +
                    "摆正歪斜的主体；增强材质质感与细节清晰度。"
                else -> "【必须修复】去除布料上的所有褶皱、折痕和压痕，让衣物平整挺括、自然垂顺；" +
                    "补全拍摄时被褶皱或角度遮挡、看不清的部位（如领口、袖口、门襟、下摆），使衣物轮廓完整；" +
                    "去除衣物表面的灰尘、毛球、污渍、头发和杂物；扶正歪斜的衣身，让衣物对称端正、平铺完整；" +
                    "增强面料质感的清晰度与细节（纹理、缝线、纽扣、拉链、口袋等清晰可见）。"
            }
            val prompt = "以参考图中的这件物品（${itemDesc}）为唯一主体，修复并美化它，生成一张高清的电商商品展示图。" +
                "⚠️ 请以参考图里**实际显示的东西**为准（图里是鞋就画鞋、是包就画包、是上衣就画上衣），" +
                "如果上面的品类名称与图不符，以图为准，绝不要把图里的物品换成别的品类或别的物品。" +
                repair +
                "【背景】替换为简洁干净的纯白色背景，光线均匀柔和无杂物阴影，主体居中完整展示，写实商业摄影风格，高清。" +
                "【绝对不可改变】这件物品原本的颜色（${colorText.ifBlank { "保持原色" }}）、款式、版型剪裁、长度、面料材质、" +
                "图案、纽扣数量与位置、拉链、口袋与缝线设计；只做修复级美化，不要重新设计，" +
                "不要改变款式，不要改颜色，不要增减任何配件或装饰，不要变成另一件物品，不要改变物品的品类。"

            // 请求体：skip_llm 模式，自己提供 recaption + 参考图序号，锁住「颜色款式不变」要求
            val body = JSONObject().apply {
                put("model", "hy-image-v3.5")
                put("task_type", "image2image")
                // 带参考图必须用图片编辑类模式（single_non_local_edit = 参考生成/整图改写）
                // 不能用 single_realistic（文生图专用，传图会报 generation_mode does not support image input）
                put("generation_mode", "single_non_local_edit")
                put("skip_llm", JSONObject().put("value", true))
                put("resize_max_pixels", 4194304) // 2K 档，尽量保留原图细节
                put("messages", JSONArray().apply {
                    // 先给参考图（user 消息里只有 image_url，不带文字指令）
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "image_url")
                                put("image_url", JSONObject().apply {
                                    put("url", "data:$mime;base64,$base64")
                                })
                            })
                        })
                    })
                    // 再用 assistant tool_calls 提供 recaption（跳过模型改写，直接锁住指令）
                    put(JSONObject().apply {
                        put("role", "assistant")
                        put("tool_calls", JSONArray().apply {
                            put(JSONObject().apply {
                                put("id", "generate@call_0")
                                put("type", "function")
                                put("function", JSONObject().apply {
                                    put("name", "generate")
                                    put("arguments", JSONObject().apply {
                                        put("recaption", prompt)
                                        put("source_image_indices_list", JSONArray().put(0))
                                    }.toString())
                                })
                            })
                        })
                    })
                })
            }

            val request = Request.Builder()
                .url(HunyuanConfig.IMAGE_BASE_URL)
                .addHeader("Authorization", "Bearer ${HunyuanConfig.API_KEY}")
                .addHeader("Content-Type", "application/json")
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()

            val reply = client.newCall(request).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    lastError = parseErrorMessage(text, resp.code)
                    return@withContext emptyList()
                }
                text
            }

            // 解析返回的图片 URL 列表，下载转存到本地
            val urls = parseImageUrls(reply)
            if (urls.isEmpty()) {
                lastError = "生图接口未返回图片，可能额度已用尽或参数有误"
            }
            val result = downloadImages(urls, count, saveDir)
            if (result.isEmpty() && urls.isNotEmpty()) {
                lastError = "图片生成成功但下载失败，请检查网络后重试"
            }
            result
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            emptyList()
        }
    }

    /** 最近一次失败的真实原因（供 UI 透传给用户） */
    @Volatile
    var lastError: String? = null
        private set

    /** 从非 2xx 响应里解析出人类可读的错误原因 */
    private fun parseErrorMessage(text: String, code: Int): String {
        return try {
            val json = JSONObject(text)
            val err = json.optJSONObject("error")
            val zh = err?.optString("message_zh", "") ?: ""
            val en = err?.optString("message", "") ?: ""
            when {
                zh.isNotBlank() -> zh
                en.isNotBlank() -> en
                else -> "服务返回错误（HTTP $code）"
            }
        } catch (e: Exception) {
            "服务返回错误（HTTP $code）"
        }
    }

    /** 从响应里提取图片 URL。兼容 data[n].url 与 choices[0].delta.image.url 两种结构 */
    private fun parseImageUrls(jsonText: String): List<String> {
        val urls = mutableListOf<String>()
        return try {
            val json = JSONObject(jsonText)
            // 方式一：data 数组
            val dataArr = json.optJSONArray("data")
            if (dataArr != null) {
                for (i in 0 until dataArr.length()) {
                    val u = dataArr.optJSONObject(i)?.optString("url") ?: ""
                    if (u.isNotBlank()) urls.add(u)
                }
            }
            // 方式二：choices[0].delta.image.url
            if (urls.isEmpty()) {
                val choices = json.optJSONArray("choices")
                val delta = choices?.optJSONObject(0)?.optJSONObject("delta")
                val imgUrl = delta?.optJSONObject("image")?.optString("url") ?: ""
                if (imgUrl.isNotBlank()) urls.add(imgUrl)
            }
            urls
        } catch (e: Exception) {
            urls
        }
    }

    /** 下载图片 URL 到本地目录，返回本地路径列表 */
    private fun downloadImages(urls: List<String>, count: Int, saveDir: File?): List<String> {
        if (urls.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        val dir = saveDir ?: File(System.getProperty("java.io.tmpdir"), "mohuan_gen").let { d ->
            d.mkdirs()
            d
        }
        dir.mkdirs()
        val limit = count.coerceIn(1, urls.size)
        for (i in 0 until limit) {
            val url = urls[i]
            try {
                // 接口返回的图片地址是 http，强制转 https 下载（Android 9+ 默认拦截明文 http，腾讯 COS 支持 https）
                val httpsUrl = if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
                val req = Request.Builder().url(httpsUrl).get().build()
                val bytes = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.bytes()
                } ?: continue
                val f = File(dir, "gen_${System.currentTimeMillis()}_$i.jpg")
                f.writeBytes(bytes)
                result.add(f.absolutePath)
            } catch (e: Exception) {
                // 单张下载失败跳过
            }
        }
        return result
    }

    private fun mimeOf(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
    }
}
