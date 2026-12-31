package com.mohuan.app.ai

import android.content.Context

/**
 * 模特试穿的「每日次数」限制：每天最多 [MAX_PER_DAY] 次（用户要求 10 次/天）。
 *
 * 用 SharedPreferences 记录「哪一天 + 当天已用次数」，跨天自动清零。
 *
 * ⚠️ 漏洞修复（2026-12-31）：之前卸载重装后本地 SharedPreferences 被清空，当日次数又从 10 开始 → 重置。
 * 现在增加「云端同步」：每次消耗后把 {date: count} 上传云端（随 CloudUserData 的 app_data JSON），
 * 启动/登录时从云端合并（取 max(本地, 云端)），这样卸载重装/换手机后当日已用次数不会丢。
 */
object TryOnQuota {

    const val MAX_PER_DAY = 10
    private const val PREF_NAME = "mohuan_tryon"
    private const val KEY_DATE = "quota_date"
    private const val KEY_COUNT = "quota_count"
    private const val KEY_PENDING = "quota_pending"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun todayKey(): String {
        val c = java.util.Calendar.getInstance()
        return "${c.get(java.util.Calendar.YEAR)}-${c.get(java.util.Calendar.MONTH) + 1}-${c.get(java.util.Calendar.DAY_OF_MONTH)}"
    }

    /** 今天已用次数（读取本地 + 已合并的云端值） */
    fun usedToday(context: Context): Int {
        val p = prefs(context)
        val key = todayKey()
        val count = if (p.getString(KEY_DATE, "") == key) p.getInt(KEY_COUNT, 0) else 0
        // 另存一份「其他日期的已用记录」：只有同一天才算
        return count
    }

    /** 今天剩余次数 */
    fun remaining(context: Context): Int = (MAX_PER_DAY - usedToday(context)).coerceAtLeast(0)

    /** 消耗一次（调用前先用 remaining 判断） */
    fun consume(context: Context) {
        val p = prefs(context)
        val used = usedToday(context)
        p.edit()
            .putString(KEY_DATE, todayKey())
            .putInt(KEY_COUNT, used + 1)
            .putBoolean(KEY_PENDING, true)
            .apply()
    }

    /** 是否有待上传的额度记录 */
    fun hasPending(context: Context): Boolean = prefs(context).getBoolean(KEY_PENDING, false)

    fun clearPending(context: Context) {
        prefs(context).edit().putBoolean(KEY_PENDING, false).apply()
    }

    /** 导出当前额度记录：{ "date": "2026-12-31", "count": 3 }（用于上传云端） */
    fun snapshot(context: Context): Pair<String, Int>? {
        val p = prefs(context)
        val date = p.getString(KEY_DATE, "") ?: ""
        val count = p.getInt(KEY_COUNT, 0)
        if (date.isBlank() || count <= 0) return null
        return date to count
    }

    /** 合并云端记录：只有同一日期才取较大值（避免多设备回退），跨天自动按新的一天算 */
    fun mergeFromCloud(context: Context, date: String, count: Int) {
        if (date.isBlank() || count <= 0) return
        val p = prefs(context)
        // 只接受今天的记录（历史日期的计数无意义）
        if (date != todayKey()) return
        val cur = usedToday(context)
        if (count > cur) {
            p.edit().putString(KEY_DATE, date).putInt(KEY_COUNT, count.coerceAtMost(MAX_PER_DAY)).apply()
        }
    }
}
