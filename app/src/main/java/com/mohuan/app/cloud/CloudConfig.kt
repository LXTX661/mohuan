package com.mohuan.app.cloud

/**
 * 云端服务配置（WorkBuddy 云服务）
 *
 * 这些是公开配置（不含密钥），服务端通过 Origin 匹配 + publishableKey 校验。
 */
object CloudConfig {
    // 云端数据平面地址
    const val ENDPOINT = "https://mohuan.app.workbuddy.host"
    // 应用标识（公开，无权限）
    const val PUBLISHABLE_KEY = "wbpk_dfk5Q9U4hM4Tq6sARpkIZF_IxcvWKzeYorXkGoU5GUjkH48ppPBY8Eg"

    // 数据库 REST 路径
    const val DB_PATH = "/.cloud/database/rest"
    // 认证路径
    const val AUTH_PATH = "/.cloud/auth"
    // 存储路径
    const val STORAGE_PATH = "/.cloud/storage"
}
