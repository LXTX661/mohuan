package com.mohuan.app.ai

/**
 * 腾讯云混元大模型配置（TokenHub 平台）。
 *
 * 说明：腾讯云混元已迁移至「大模型服务平台 TokenHub」，
 * 采用 OpenAI 兼容协议 + API Key（Bearer）鉴权，不再使用旧平台的 SecretId/SecretKey 签名。
 */
object HunyuanConfig {
    /** 接口地址（广州地域，OpenAI 兼容） */
    const val BASE_URL = "https://tokenhub.tencentmaas.com/v1/chat/completions"

    /** 图生图接口地址（混元 Hy-Image-3.5 图片生成） */
    const val IMAGE_BASE_URL = "https://tokenhub.tencentmaas.com/v1/wand/hunyuan-image/generation"

    /** API Key（TokenHub 控制台「API Key 管理」创建，sk- 开头） */
    const val API_KEY = "sk-Za1JWrs4dCKjDLQFsxSNzFrTjyVJ7yGwOf0zjFVUSFjLj88t"

    /** 模型名称：Hy4.1 flash，轻量高效，适合高频日常场景，新用户有免费额度 */
    const val MODEL = "hy4-flash"

    /** 超时（毫秒） */
    const val TIMEOUT_MS = 20_000L

    /** 是否启用 AI 增强（关掉后走纯本地规则，不产生任何调用） */
    const val ENABLED = true
}
