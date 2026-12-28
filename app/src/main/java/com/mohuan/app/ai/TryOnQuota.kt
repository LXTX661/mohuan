package com.mohuan.app.ai

import android.content.Context

/**
 * 模特试穿的「每日次数」限制：每天最多 [MAX_PER_DAY] 次（用户要求 10 次/天）。
 *
 * 用 SharedPreferences 记录「哪一天 + 当天已用次数」，跨天自动清零。
 */
object TryOnQuota {

    const val MAX_PER_DAY = 10
    private const val PREF_NAME = "mohuan_tryon"
    private const val KEY_DATE = "quota_date"
    private const val KEY_COUNT = "quota_count"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun todayKey(): String {
        val c = java.util.Calendar.getInstance()
        return "${c.get(java.util.Calendar.YEAR)}-${c.get(java.util.Calendar.MONTH) + 1}-${c.get(java.util.Calendar.DAY_OF_MONTH)}"
    }

    /** 今天已用次数 */
    fun usedToday(context: Context): Int {
        val p = prefs(context)
        return if (p.getString(KEY_DATE, "") == todayKey()) p.getInt(KEY_COUNT, 0) else 0
    }

    /** 今天剩余次数 */
    fun remaining(context: Context): Int = (MAX_PER_DAY - usedToday(context)).coerceAtLeast(0)

    /** 消耗一次（调用前先用 remaining 判断） */
    fun consume(context: Context) {
        val p = prefs(context)
        val used = usedToday(context)
        p.edit().putString(KEY_DATE, todayKey()).putInt(KEY_COUNT, used + 1).apply()
    }
}
