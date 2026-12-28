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
 * 模特试穿：把一套搭配「穿到模特身上」，生成接近实拍的静态照片。
 *
 * 做法（已用真实接口原型验证通过）：
 *  图1 = 模特底图（用户自己的全身照，纯色背景）
 *  图2..N = 这套搭配里的衣物照片（上装/下装/外套/鞋/配饰）
 *  用 skip_llm 自己写 recaption，明确「只替换衣服，保留模特的脸/发型/身材/姿势/背景」，
 *  输出写实照片质感、不要动画。
 *
 * 与 [HunyuanImageGen] 共用同一套 TokenHub Hy-Image-3.5 接口，区别：
 *  - 输入是多张图（模特 + 多件衣物）
 *  - 结果只有 1 张，并且按「搭配指纹」命名 → 同一套搭配可缓存、不重复生成
 */
class HunyuanTryOn {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** 最近一次失败的真实原因（供 UI 透传） */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * 生成一套搭配的试穿图。
     *
     * @param modelPath   模特底图（纯色背景的全身照）本地路径
     * @param items       这套搭配的衣物（按 内搭/上装/外套/下装/连衣裙/鞋/配饰 顺序传入）
     * @param saveDir     保存目录（试穿缓存目录）
     * @param cacheName   缓存文件名（不含扩展名），同一套搭配固定不变 → 命中缓存不重复消耗算力
     * @return 成功返回图片本地路径；失败返回 null（原因见 [lastError]）
     */
    suspend fun generate(
        modelPath: String,
        items: List<Pair<String, String>>, // (photoPath, 角色+描述，如 "上装-白色卫衣")
        saveDir: File,
        cacheName: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            lastError = null
            val modelFile = File(modelPath)
            if (!modelFile.exists()) {
                lastError = "模特底图不存在，请先设置模特照片"
                return@withContext null
            }

            // 命中缓存：同一套搭配直接返回，不重复消耗算力
            saveDir.mkdirs()
            val cacheFile = File(saveDir, "$cacheName.jpg")
            if (cacheFile.exists() && cacheFile.length() > 0) {
                return@withContext cacheFile.absolutePath
            }

            // 模特底图：缩到 1024 长边再传（原图 3072×4096 太大，接口会被拖慢）
            val modelB64 = ImageBase64.encode(modelPath, maxDim = 1024, quality = 88)
            if (modelB64 == null) {
                lastError = "模特底图读取失败，请重新设置模特照片"
                return@withContext null
            }

            // 衣物图片：逐张压缩后转 base64
            val itemB64s = items.mapNotNull { (path, _) ->
                ImageBase64.encode(path, maxDim = 800, quality = 80)
            }
            if (itemB64s.isEmpty()) {
                lastError = "这套搭配里没有可用的衣物照片"
                return@withContext null
            }

            // 构造「要换哪些部位」的指令：按衣物角色说明，让模型知道必须换、换在哪里
            val itemDesc = items.joinToString("；") { (_, desc) -> desc }

            // 穿搭层级（从里到外）：内搭 → 上装 → 马甲（中间层）→ 外套 → 下装 → 鞋。
            // 用户反馈的真实错误：马甲被穿在了羽绒服外面（实际生活里马甲应穿在羽绒服里面、内搭外面）。
            // 这里把层级顺序写死进指令，防止模型乱套。
            val layerHint =
                "【穿搭层级 · 从里到外严格按顺序穿】" +
                    "内搭（最贴身衣层）→ 上装 → 马甲/羽绒马甲（中间层）→ 外套（羽绒服/大衣等最外层）→ 下装 → 鞋子。" +
                    "马甲/羽绒马甲必须穿在所有外套的里面：它压在外套下面，只从外套的开襟/领口露出；" +
                    "绝对不能把马甲套在羽绒服/外套外面！反过来，外套是最外面一层，要盖在马甲和上装外面。" +
                    "穿马甲时，马甲里面必须能看到一件内搭/上装（领口/袖口自然露出），不能光着穿马甲。" +
                    "如果同一套里同时有「马甲」和「外套」，画面中必须能看到：内搭 → 马甲 → 外套，三层依次叠穿。" +
                    "全身只有下装处能看到裤子、脚上是鞋子，不要出现重复的衣物或错位的叠穿。"

            val prompt =
                "这是一张真实照片：图1是同一位站在纯色背景前的模特（保留他的脸、发型、身材、姿势、站姿和背景完全不变）。" +
                    "请把模特身上的衣服，换成图2~图${itemB64s.size + 1}中对应的衣物：${itemDesc}。" +
                    layerHint +
                    "【换装要求】只替换指定部位的衣物，其他部位（脸、头发、手、没被替换的衣物、背景）保持原样；" +
                    "换上的衣物要自然贴合模特的身体——衣长、袖长、肩宽、裤长随模特体型自然变化，走路/站立时的垂坠和轻微褶皱要真实；" +
                    "衣物的颜色、款式、材质、图案、纽扣、拉链等细节必须与对应参考图一致，不要改成别的颜色或款式。" +
                    "【画面质感】写实商业摄影风格，自然光线，布料有真实纹理，画面干净，清晰高清；" +
                    "绝对不要卡通、插画、3D 渲染、动画或夸张美颜效果。" +
                    "【背景】保持图1的纯色背景不变，不要加任何杂物。"

            val userContent = JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$modelB64"))
                })
                itemB64s.forEach { b64 ->
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    })
                }
            }

            val body = JSONObject().apply {
                put("model", "hy-image-v3.5")
                put("task_type", "image2image")
                put("generation_mode", "single_non_local_edit")
                put("skip_llm", JSONObject().put("value", true))
                put("resize_max_pixels", 4194304)
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", userContent)
                    })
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
                                        // 0 = 模特底图，1..N = 各件衣物
                                        put("source_image_indices_list", JSONArray().apply {
                                            put(0)
                                            for (i in 1..itemB64s.size) put(i)
                                        })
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
                    return@withContext null
                }
                text
            }

            val url = parseImageUrl(reply)
            if (url.isBlank()) {
                lastError = "试穿接口未返回图片，请稍后重试"
                return@withContext null
            }

            // 下载图片（接口返回 http，强制转 https）
            val httpsUrl = if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
            val imgReq = Request.Builder().url(httpsUrl).get().build()
            val bytes = client.newCall(imgReq).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
            if (bytes == null || bytes.isEmpty()) {
                lastError = "试穿图片下载失败，请检查网络后重试"
                return@withContext null
            }
            cacheFile.writeBytes(bytes)
            cacheFile.absolutePath
        } catch (e: Exception) {
            lastError = "网络请求失败：${e.message ?: "未知错误"}"
            null
        }
    }

    /**
     * 把用户上传的模特全身照的**背景替换成纯色**（默认浅灰白），但**人物样貌完全不变**。
     *
     * 需求（用户明确要求）：「一张人物底图后，自动把这个人物底图的背景换成纯色的，但是不能改变人物的样貌。」
     * 做法：图生图 single_non_local_edit + skip_llm，明确「只改背景，人物=脸/发型/皮肤/服装/姿势全部保持原样」。
     *
     * @param srcPath  原图（用户上传的全身照）
     * @param dstFile  输出文件（覆盖 model.jpg 前先写临时文件）
     * @param bgColor  目标背景纯色，默认「浅灰白」
     * @return 成功返回输出文件路径；失败返回 null（原因见 lastError）
     */
    suspend fun removeBackground(srcPath: String, dstFile: File, bgColor: String = "浅灰白纯色"): String? =
        withContext(Dispatchers.IO) {
            try {
                lastError = null
                val b64 = ImageBase64.encode(srcPath, maxDim = 1280, quality = 90)
                if (b64 == null) {
                    lastError = "模特底图读取失败，请重新选择照片"
                    return@withContext null
                }
                val prompt =
                    "这是一张人像全身照：请只把背景换成干净的${bgColor}（均匀纯色，无纹理、无杂物、无家具、无墙裙踢脚线）。" +
                        "⚠️ 人物本身必须完全保持不变：脸型、五官、表情、发型、发际线、肤色、体型、身材、站姿、手势、" +
                        "身上穿的衣服的颜色/款式/材质、鞋子的款式/颜色，全部与原图一模一样，不能美化、不能改脸、不能改身材、不能换衣服。" +
                        "只做「抠图换底」：保留人物完整的轮廓与边缘（头发边缘自然、不要有毛边或白边），" +
                        "人物脚下的影子可以保留一点点自然投影，其余区域都是纯色背景。" +
                        "写实照片质感，不要卡通、不要插画、不要 3D 渲染、不要磨皮美颜。"

                val body = JSONObject().apply {
                    put("model", "hy-image-v3.5")
                    put("task_type", "image2image")
                    put("generation_mode", "single_non_local_edit")
                    put("skip_llm", JSONObject().put("value", true))
                    put("resize_max_pixels", 4194304)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "image_url")
                                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                                })
                            })
                        })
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
                        return@withContext null
                    }
                    text
                }
                val url = parseImageUrl(reply)
                if (url.isBlank()) {
                    lastError = "换背景失败：接口未返回图片，请稍后重试"
                    return@withContext null
                }
                val httpsUrl = if (url.startsWith("http://")) url.replaceFirst("http://", "https://") else url
                val imgReq = Request.Builder().url(httpsUrl).get().build()
                val bytes = client.newCall(imgReq).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.bytes()
                }
                if (bytes == null || bytes.isEmpty()) {
                    lastError = "换背景图片下载失败，请检查网络后重试"
                    return@withContext null
                }
                dstFile.parentFile?.mkdirs()
                dstFile.writeBytes(bytes)
                dstFile.absolutePath
            } catch (e: Exception) {
                lastError = "换背景失败：${e.message ?: "未知错误"}"
                null
            }
        }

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

    private fun parseImageUrl(jsonText: String): String {
        return try {
            val json = JSONObject(jsonText)
            val dataArr = json.optJSONArray("data")
            if (dataArr != null) {
                for (i in 0 until dataArr.length()) {
                    val u = dataArr.optJSONObject(i)?.optString("url") ?: ""
                    if (u.isNotBlank()) return u
                }
            }
            val choices = json.optJSONArray("choices")
            choices?.optJSONObject(0)?.optJSONObject("delta")?.optJSONObject("image")?.optString("url") ?: ""
        } catch (e: Exception) {
            ""
        }
    }
}
