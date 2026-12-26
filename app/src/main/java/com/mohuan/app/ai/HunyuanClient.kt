package com.mohuan.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 腾讯云混元（TokenHub）AI 客户端。
 *
 * 调用 OpenAI 兼容的 /v1/chat/completions 接口，Bearer 鉴权。
 * 支持纯文本对话与「文本 + 图片」多模态输入（图片以 Base64 data URL 传入）。
 */
class HunyuanClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 发起一次纯文本对话。
     *
     * @param system  系统提示词（设定 AI 角色与任务）
     * @param user    用户输入
     * @return 成功返回 AI 回复文本；失败返回 null（调用方回退到纯规则结果）
     */
    suspend fun chat(system: String, user: String): String? {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", system)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", user)
            })
        }
        return post(messages)
    }

    /**
     * 发起一次「文本 + 图片」多模态对话（用于拍照识别衣物）。
     *
     * @param system      系统提示词
     * @param userText    文本指令
     * @param imageBase64 图片的纯 Base64 编码（不含 data: 前缀）
     * @param mimeType    图片 MIME 类型，如 "image/jpeg" / "image/png"
     * @return 成功返回 AI 回复文本；失败返回 null
     */
    suspend fun chatWithImage(
        system: String,
        userText: String,
        imageBase64: String,
        mimeType: String = "image/jpeg"
    ): String? {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", system)
            })
            put(JSONObject().apply {
                put("role", "user")
                // content 为数组：先图片，后文本指令
                put("content", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply {
                            put("url", "data:$mimeType;base64,$imageBase64")
                        })
                    })
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", userText)
                    })
                })
            })
        }
        return post(messages)
    }

    /**
     * 发起一次「文本 + 多张图片」多模态对话。
     * @param images 列表元素为 (base64纯编码, mimeType)，顺序即图片在消息中的顺序（图1、图2…）
     */
    suspend fun chatWithImages(
        system: String,
        userText: String,
        images: List<Pair<String, String>>
    ): String? {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", system)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray().apply {
                    images.forEach { (b64, mime) ->
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", "data:$mime;base64,$b64")
                            })
                        })
                    }
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", userText)
                    })
                })
            })
        }
        return post(messages)
    }

    /** 发送请求并解析文本内容 */
    private suspend fun post(messages: JSONArray): String? = withContext(Dispatchers.IO) {
        if (!HunyuanConfig.ENABLED) return@withContext null
        try {
            val body = JSONObject().apply {
                put("model", HunyuanConfig.MODEL)
                put("messages", messages)
                put("stream", false)
                // 降低随机性，让输出更稳定、可解析
                put("temperature", 0.3)
            }

            val request = Request.Builder()
                .url(HunyuanConfig.BASE_URL)
                .addHeader("Authorization", "Bearer ${HunyuanConfig.API_KEY}")
                .addHeader("Content-Type", "application/json")
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = resp.body?.string() ?: return@withContext null
                parseContent(text)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 解析 OpenAI 兼容响应，取出 choices[0].message.content */
    private fun parseContent(jsonText: String): String? {
        return try {
            val json = JSONObject(jsonText)
            val choices = json.optJSONArray("choices") ?: return null
            val first = choices.optJSONObject(0) ?: return null
            val message = first.optJSONObject("message") ?: return null
            val content = message.optString("content", "")
            content.ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }
}
