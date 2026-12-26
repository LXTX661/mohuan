package com.mohuan.app.cloud

import org.json.JSONObject

/**
 * 云端认证：手机号短信验证码登录（Phone OTP，CloudBase 兼容）
 *
 * 流程（已实测接口可用）：
 * 1. sendOtp：POST /v1/verification {phone_number:"+86 138...", target:"ANY"} → verification_id (+ is_user)
 * 2. verifyOtp：POST /v1/verification/verify {verification_id, verification_code} → verification_token
 * 3. login：POST /v1/signup 或 /v1/signin?client_id=<projectId> {phone_number, verification_token} → access_token + sub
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

    /** 发送验证码后，云端告知该手机号是否已注册（决定登录走 signin 还是 signup） */
    var isExistingUser: Boolean = false
        private set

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
        // 云端返回 is_user，标记该手机号是否已注册
        isExistingUser = json.optBoolean("is_user", false)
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
     *
     * 实测确认的正确链路（CloudBase 手机验证码登录）：
     * 1. verify：POST /v1/verification/verify {verification_id, verification_code} → verification_token
     * 2. 登录：POST /v1/signup?client_id=<projectId> {phone_number, verification_token}
     *    或  POST /v1/signin?client_id=<projectId> {phone_number, verification_token}
     *    - 首次登录走 signup（自动注册）；已注册用户走 signin。
     *    - 必须带 client_id（项目 ID）query 参数，否则报 "issued for another client"。
     *    - 请求体必须同时含 phone_number 与 verification_token，否则报 "User not exist"。
     */
    suspend fun verifyAndSignIn(phone: String, verificationId: String, code: String): String? {
        // 1. 校验验证码
        val verifyBody = JSONObject().apply {
            put("verification_id", verificationId)
            put("verification_code", code)
        }
        val verifyResp = client.post(CloudConfig.AUTH_PATH + "/v1/verification/verify", verifyBody, withAuth = false)
        if (!verifyResp.isSuccess) {
            lastOtpError = "验证码错误或已过期，请重试"
            return null
        }
        val verifyJson = verifyResp.json() ?: run {
            lastOtpError = "验证码服务响应异常"
            return null
        }
        val verificationToken = verifyJson.optString("verification_token", "")
            .ifBlank { verifyJson.optString("token", "") }
        if (verificationToken.isBlank()) {
            lastOtpError = "验证码服务响应异常"
            return null
        }

        // 2. 登录：优先 signup（幂等，首次注册 / 已注册均能拿到 token），失败再试 signin
        val loginBody = JSONObject().apply {
            put("phone_number", phone)
            put("verification_token", verificationToken)
        }
        val clientId = resolveClientId()

        // 先 signup（新用户注册即登录；对已存在用户，多数实现会直接返回会话）
        var sessionJson = trySignInPath("/v1/signup", clientId, loginBody)
        // signup 未成功（如用户已存在且 signup 不允许重复）则回退 signin
        if (sessionJson == null) {
            sessionJson = trySignInPath("/v1/signin", clientId, loginBody)
        }

        if (sessionJson == null) {
            lastOtpError = "登录失败，请稍后重试"
            return null
        }

        // 提取 access_token 和用户 id
        val accessToken = sessionJson.optString("access_token", "")
            .ifBlank { sessionJson.optString("accessToken", "") }
        if (accessToken.isBlank()) {
            lastOtpError = "登录响应异常"
            return null
        }

        // 用户 id：优先取 user.id，其次取 sub 字段，最后从 token JWT 解析 sub 兜底
        val userObj = sessionJson.optJSONObject("user")
        var uid = (userObj?.optString("id", "") ?: "")
            .ifBlank { sessionJson.optString("sub", "") }
        if (uid.isBlank()) {
            uid = parseSubFromToken(accessToken)
        }

        client.accessToken = accessToken
        client.userId = uid.ifBlank { null }
        lastOtpError = null
        return accessToken
    }

    /**
     * 执行一次登录/注册请求（signup 或 signin）。
     * 成功返回 session JSON，失败返回 null 并记录错误。
     */
    private suspend fun trySignInPath(path: String, clientId: String, body: JSONObject): JSONObject? {
        val query = if (clientId.isBlank()) "" else "?client_id=$clientId"
        val resp = client.post(CloudConfig.AUTH_PATH + path + query, body, withAuth = false)
        if (!resp.isSuccess) {
            val json = resp.json()
            // 用户已存在时 signup 可能报错，静默交由上层回退 signin
            return null
        }
        return resp.json()
    }

    /**
     * 解析 client_id。CloudBase 登录接口要求 client_id 与验证码签发时一致。
     * 实际等于项目 ID（project id），从云服务公开配置读取；缺省时留空（服务端可能用环境 ID 兜底）。
     */
    private fun resolveClientId(): String = CloudConfig.PROJECT_ID

    /**
     * 从 access_token（JWT）的 payload 里解析 sub 字段作为 uid 兜底。
     */
    private fun parseSubFromToken(token: String): String {
        return runCatching {
            val parts = token.split('.')
            if (parts.size < 2) return ""
            val json = String(android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP))
            JSONObject(json).optString("sub", "")
        }.getOrDefault("")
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
