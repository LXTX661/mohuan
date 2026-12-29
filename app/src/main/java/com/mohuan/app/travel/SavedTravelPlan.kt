package com.mohuan.app.travel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 已保存的出行计划（本地 SharedPreferences 持久化）：
 *
 * - 保存后：在计划日期范围内、且 App 定位到计划城市时，
 *   主页「穿搭推荐」只推荐计划里「携带的衣物」（planItemIds）。
 * - 「回避」：把某件衣物从本次计划的「可用衣物」里剔除（avoidedIds），
 *   并在携带清单里自动换一件同类衣物补上（替换只作用于 planItemIds 的新增件，不删除原来已携带）。
 * - 删除计划后：不再生效，主页恢复全衣橱推荐。
 */
object SavedTravelPlanStore {

    private const val PREF_NAME = "mohuan_travel_plans"
    private const val KEY_PLANS = "plans_json"

    data class SavedPlan(
        val id: Long,
        val city: String,
        val startDate: String,
        val endDate: String,
        /** 本次计划携带的衣物 id（用于主页推荐限定与定位判断） */
        val planItemIds: List<Long>,
        /** 计划中「回避」的衣物 id（不在本次计划中使用） */
        val avoidedIds: List<Long>,
        /** 保存时快照的携带清单（品类→单品 id+描述），用于展示 */
        val packingSnapshot: List<PackingGroup>,
        val createdAt: Long = System.currentTimeMillis()
    )

    data class PackingGroup(
        val category: String,
        val items: List<PackingEntry>
    )

    data class PackingEntry(
        val itemId: Long,
        val label: String,
        val photoPath: String = ""
    )

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun loadAll(ctx: Context): List<SavedPlan> {
        val raw = prefs(ctx).getString(KEY_PLANS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SavedPlan(
                    id = o.optLong("id"),
                    city = o.optString("city"),
                    startDate = o.optString("startDate"),
                    endDate = o.optString("endDate"),
                    planItemIds = o.optJSONArray("planItemIds")?.let { a ->
                        (0 until a.length()).map { a.optLong(it) }
                    } ?: emptyList(),
                    avoidedIds = o.optJSONArray("avoidedIds")?.let { a ->
                        (0 until a.length()).map { a.optLong(it) }
                    } ?: emptyList(),
                    packingSnapshot = o.optJSONArray("packing")?.let { a ->
                        (0 until a.length()).mapNotNull { gi ->
                            val g = a.optJSONObject(gi) ?: return@mapNotNull null
                            val items = g.optJSONArray("items")?.let { ia ->
                                (0 until ia.length()).mapNotNull { ii ->
                                    val io = ia.optJSONObject(ii) ?: return@mapNotNull null
                                    PackingEntry(
                                        itemId = io.optLong("itemId"),
                                        label = io.optString("label"),
                                        photoPath = io.optString("photoPath")
                                    )
                                }
                            } ?: emptyList()
                            PackingGroup(category = g.optString("category"), items = items)
                        }
                    } ?: emptyList(),
                    createdAt = o.optLong("createdAt")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveAll(ctx: Context, plans: List<SavedPlan>) {
        val arr = JSONArray()
        plans.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("city", p.city)
                put("startDate", p.startDate)
                put("endDate", p.endDate)
                put("planItemIds", JSONArray(p.planItemIds))
                put("avoidedIds", JSONArray(p.avoidedIds))
                put("createdAt", p.createdAt)
                put("packing", JSONArray().apply {
                    p.packingSnapshot.forEach { g ->
                        put(JSONObject().apply {
                            put("category", g.category)
                            put("items", JSONArray().apply {
                                g.items.forEach { e ->
                                    put(JSONObject().apply {
                                        put("itemId", e.itemId)
                                        put("label", e.label)
                                        put("photoPath", e.photoPath)
                                    })
                                }
                            })
                        })
                    }
                })
            })
        }
        prefs(ctx).edit().putString(KEY_PLANS, arr.toString()).apply()
    }

    /** 取出当前「生效中」的出行计划：日期范围包含今天 */
    fun currentActive(ctx: Context, today: String = todayStr()): SavedPlan? {
        val plans = loadAll(ctx)
        return plans.firstOrNull { today >= it.startDate && today <= it.endDate }
    }

    /** 删除某个计划 */
    fun delete(ctx: Context, planId: Long) {
        val plans = loadAll(ctx).filter { it.id != planId }
        saveAll(ctx, plans)
    }

    /** 添加/保存计划（同城市同日期覆盖） */
    fun upsert(ctx: Context, plan: SavedPlan) {
        val plans = loadAll(ctx)
        val filtered = plans.filterNot {
            it.id == plan.id || (it.city == plan.city && it.startDate == plan.startDate && it.endDate == plan.endDate)
        }
        saveAll(ctx, filtered + plan)
    }

    fun todayStr(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    /** 判断定位到的城市名是否与计划城市匹配（去掉「市」字后包含即算，如「三亚市」≈「三亚」） */
    fun cityMatches(locationCity: String?, planCity: String): Boolean {
        if (locationCity.isNullOrBlank() || planCity.isBlank()) return false
        val a = locationCity.replace("市", "").trim()
        val b = planCity.replace("市", "").trim()
        return a.contains(b) || b.contains(a)
    }
}
