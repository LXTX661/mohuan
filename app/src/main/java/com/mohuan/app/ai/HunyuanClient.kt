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
 * 单次对话、非流式，返回 assistant 文本内容。
 */
class HunyuanClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(HunyuanConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 发起一次对话。
     *
     * @param system  系统提示词（设定 AI 角色与任务）
     * @param user    用户输入（衣橱 + 天气 + 候选搭配）
     * @return 成功返回 AI 回复文本；失败返回 null（调用方回退到纯规则结果）
     */
    suspend fun chat(system: String, user: String): String? = withContext(Dispatchers.IO) {
        if (!HunyuanConfig.ENABLED) return@withContext null
        try {
            val body = JSONObject().apply {
                put("model", HunyuanConfig.MODEL)
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", system)
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", user)
                    })
                })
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
