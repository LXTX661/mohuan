package com.mohuan.app.cloud

import org.json.JSONObject

/**
 * 云端认证：手机号短信验证码登录（Phone OTP，GoTrue 兼容）
 *
 * 流程（已实测接口可用）：
 * 1. sendOtp：POST /v1/verification {phone_number:"+86 138...", target:"ANY"} → verification_id
 * 2. verifyOtp：POST /v1/verification/verify {verification_id, verification_code} → verification_token
 * 3. signIn：POST /v1/signin {username: phone, verification_token} → access_token + user.id
 */
class CloudAuth(private val client: CloudClient) {

    /** 把用户输入的手机号格式化为国际格式，如 "13800138000" -> "+86 13800138000" */
    fun formatPhone(input: String): String {
        val digits = input.trim().filter { it.isDigit() }
        // 中国大陆手机号：11 位，1 开头
        return when {
            digits.startsWith("86") && digits.length == 13 -> "+86 ${digits.drop(2)}"
            digits.length == 11 && digits.startsWith("1") -> "+86 $digits"
            else -> input.trim()
        }
    }

    /**
     * 发送验证码。返回 verificationId 供下一步校验；null 表示发送失败。
     */
    suspend fun sendOtp(phone: String): String? {
        val body = JSONObject().apply {
            put("phone_number", phone)
            put("target", "ANY")
        }
        val resp = client.post(CloudConfig.AUTH_PATH + "/v1/verification", body, withAuth = false)
        if (!resp.isSuccess) {
            lastOtpError = extractError(resp.body)
            return null
        }
        val json = resp.json() ?: run {
            lastOtpError = "验证码服务响应异常"
            return null
        }
        val vid = json.optString("verification_id", "")
            .ifBlank { json.optString("id", "") }
        if (vid.isBlank()) {
            lastOtpError = extractError(resp.body)
            return null
        }
        lastOtpError = null
        return vid
    }

    /** 最近一次发送验证码失败的具体原因（用于提示用户） */
    var lastOtpError: String? = null
        private set

    /** 从云端错误响应中提取可读的错误信息 */
    private fun extractError(body: String?): String {
        if (body.isNullOrBlank()) return "验证码发送失败，请稍后重试"
        return runCatching {
            val json = JSONObject(body)
            val desc = json.optString("error_description", "")
            if (desc.isNotBlank()) {
                // 常见错误转成中文提示
                when {
                    desc.contains("PhoneNumberDailyLimit", true) ||
                        desc.contains("LimitExceeded", true) ->
                        "该手机号今日发送验证码次数已达上限，请明天再试"
                    desc.contains("InvalidArgument", true) ||
                        desc.contains("regex", true) ->
                        "手机号格式不正确，请检查后重试"
                    desc.contains("not found", true) ->
                        "该手机号未注册，请确认号码正确"
                    else -> desc
                }
            } else {
                json.optString("error", "验证码发送失败，请稍后重试")
            }
        }.getOrElse { "验证码发送失败，请稍后重试" }
    }

    /**
     * 校验验证码并登录。返回 accessToken；null 表示失败。
     */
    suspend fun verifyAndSignIn(phone: String, verificationId: String, code: String): String? {
        // 1. 校验验证码
        val verifyBody = JSONObject().apply {
            put("verification_id", verificationId)
            put("verification_code", code)
        }
        val verifyResp = client.post(CloudConfig.AUTH_PATH + "/v1/verification/verify", verifyBody, withAuth = false)
        if (!verifyResp.isSuccess) return null
        val verifyJson = verifyResp.json() ?: return null
        val verificationToken = verifyJson.optString("verification_token", "")
            .ifBlank { verifyJson.optString("token", "") }
        if (verificationToken.isBlank()) return null

        // 2. 用 verification_token 登录（手机验证码登录只需 verification_token，不需要 username）
        val signInBody = JSONObject().apply {
            put("verification_token", verificationToken)
        }
        val signInResp = client.post(CloudConfig.AUTH_PATH + "/v1/signin", signInBody, withAuth = false)
        if (!signInResp.isSuccess) return null
        val sessionJson = signInResp.json() ?: return null

        // 提取 access_token 和 user id（CloudBase 返回 token_type + access_token + refresh_token + sub）
        val accessToken = sessionJson.optString("access_token", "")
            .ifBlank { sessionJson.optString("accessToken", "") }
        if (accessToken.isBlank()) return null

        // 用户 id：优先取 user.id，其次取 sub 字段
        val userObj = sessionJson.optJSONObject("user")
        val uid = (userObj?.optString("id", "") ?: "")
            .ifBlank { sessionJson.optString("sub", "") }

        client.accessToken = accessToken
        client.userId = uid.ifBlank { null }
        return accessToken
    }

    /**
     * 退出登录
     */
    suspend fun signOut() {
        client.post(CloudConfig.AUTH_PATH + "/v1/user/signout", JSONObject(), withAuth = true)
        client.accessToken = null
        client.userId = null
    }
}
