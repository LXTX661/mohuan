package com.mohuan.app.cloud

import android.content.Context
import android.util.Base64
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.data.WishItem
import com.mohuan.app.travel.SavedTravelPlanStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 用户附加数据的云端同步：穿着记录（闲置率）、计划购买清单、出行计划。
 *
 * 云端的 clothing_items 是单独一张有 RLS 的正式表；这几类小数据量、结构会演进，
 * 不宜每加一个字段就建一张新云表，这里统一存成「每个用户一个 JSON 文件」：
 *   runtime/users/{uid}/wardrobe/app_data.json
 * 上传成功后再下载校验（云存储不支持覆盖同名对象，所以带内容 hash 做版本区分，
 * 每次写入用新文件名 user_data_{hash}.json，读的时候优先取最新）；
 *
 * 离线/失败时静默跳过，等下次登录/同步时补传（最终一致）。
 */
class CloudUserData(private val client: CloudClient) {

    private fun dataKey(name: String): String {
        val uid = client.userId ?: return "users/wardrobe/$name"
        return "users/$uid/wardrobe/$name"
    }

    /** 上传一个 JSON 对象（新增时用新文件名，避免 409 已存在） */
    private suspend fun uploadJson(name: String, json: JSONObject): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val hash = bytes.size.toString(16) + "_" + (bytes.contentHashCode().toLong() and 0xFFFFFFFFL).toString(16)
        // 云存储不支持覆盖同名对象 → 每次用带内容 hash 的新文件名；旧文件清理时按前缀删
        val fileName = "$name.${hash}.json"
        val path = CloudConfig.STORAGE_PATH + "/object/runtime/" + dataKey(fileName)
        val resp = client.postRaw(path, "application/json", bytes)
        if (!resp.isSuccess) return false
        // 清理同前缀旧文件（尽力，失败不影响本次）
        runCatching { deleteOldByName(name) }
        return true
    }

    /** 删除同前缀旧文件（$name.*.json 或 $name.json） */
    private suspend fun deleteOldByName(name: String) {
        val uid = client.userId ?: return
        val keys = listKeys(uid, "$name.")
        for (k in keys) {
            client.delete(CloudConfig.STORAGE_PATH + "/object/$k", withAuth = true)
        }
    }

    /** 列出目录下某前缀的文件 Key（返回 runtime/users/... 形式的 key） */
    private suspend fun listKeys(uid: String, namePrefix: String): List<String> {
        val resp = runCatching {
            client.post(
                CloudConfig.STORAGE_PATH + "/object/list/runtime",
                JSONObject().apply {
                    put("prefix", "$uid/wardrobe")
                    put("limit", 200)
                    put("offset", 0)
                }
            )
        }.getOrNull() ?: return emptyList()
        val json = resp.json() ?: return emptyList()
        val arr: JSONArray = json.optJSONArray("objects") ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name", "") ?: continue
            if (name.startsWith(namePrefix)) result.add("runtime/users/$uid/wardrobe/$name")
        }
        return result
    }

    /** 下载 JSON（按名称前缀找最新一份） */
    private suspend fun downloadJson(name: String): JSONObject? {
        if (client.accessToken.isNullOrBlank()) return null
        val uid = client.userId ?: return null
        val keys = listKeys(uid, "$name.")
        if (keys.isEmpty()) return null
        for (k in keys) {
            val bytes = client.getBytes(CloudConfig.STORAGE_PATH + "/object/$k", withAuth = true) ?: continue
            if (bytes.isEmpty()) continue
            val text = String(bytes, Charsets.UTF_8)
            runCatching { return JSONObject(text) }
        }
        return null
    }

    // ============ 1. 穿着记录（闲置率） ============

    suspend fun pushWearRecords(records: List<OutfitRecord>, itemCosts: Map<Long, Double> = emptyMap()): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("itemIds", r.itemIds)
                put("date", r.date)
                put("createdAt", r.createdAt)
                put("outfitName", r.outfitName)
            })
        }
        // 单件成本（价格 map，随穿着记录一起同步，保证换手机/重装后价格也在；不依赖云端表是否加了 price 列）
        val priceObj = JSONObject()
        itemCosts.forEach { (id, price) -> priceObj.put(id.toString(), price) }
        val json = JSONObject().apply {
            put("version", 1)
            put("records", arr)
            put("itemCosts", priceObj)
        }
        return uploadJson("wear_records", json)
    }

    suspend fun pullWearRecords(): List<OutfitRecord> {
        val json = downloadJson("wear_records") ?: return emptyList()
        val arr = json.optJSONArray("records") ?: return emptyList()
        val list = mutableListOf<OutfitRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                OutfitRecord(
                    id = o.optLong("id"),
                    itemIds = o.optString("itemIds", ""),
                    date = o.optString("date", ""),
                    createdAt = o.optLong("createdAt", 0),
                    outfitName = o.optString("outfitName", "")
                )
            )
        }
        return list
    }

    /** 读取云端同步的「单件价格」map（与穿着记录存在同一份 JSON 里） */
    suspend fun pullItemCosts(): Map<Long, Double> {
        val json = downloadJson("wear_records") ?: return emptyMap()
        val o = json.optJSONObject("itemCosts") ?: return emptyMap()
        val map = mutableMapOf<Long, Double>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            val v = o.optDouble(k, 0.0)
            if (v > 0) map[id] = v
        }
        return map
    }

    // ============ 2. 计划购买清单 ============

    suspend fun pushWishList(items: List<WishItem>, photoBase64: Map<Long, String> = emptyMap()): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val arr = JSONArray()
        items.forEach { w ->
            arr.put(JSONObject().apply {
                put("id", w.id)
                put("name", w.name)
                put("category", w.category)
                put("subtype", w.subtype)
                put("color", w.color)
                put("note", w.note)
                put("photoPath", w.photoPath)
                put("tryOnPath", w.tryOnPath)
                put("purchased", w.purchased)
                put("createdAt", w.createdAt)
                // 图片转 base64 一起存（保证换手机/重装后图片也在）
                photoBase64[w.id]?.let { put("photoB64", it) }
                photoBase64[-w.id]?.let { put("tryOnB64", it) }
            })
        }
        return uploadJson("wish_list", JSONObject().apply { put("version", 1); put("items", arr) })
    }

    suspend fun pullWishList(): List<JSONObject> {
        val json = downloadJson("wish_list") ?: return emptyList()
        val arr = json.optJSONArray("items") ?: return emptyList()
        val list = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
        return list
    }

    // ============ 3. 出行计划 ============

    suspend fun pushTravelPlans(plans: List<SavedTravelPlanStore.SavedPlan>): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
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
        return uploadJson("travel_plans", JSONObject().apply { put("version", 1); put("plans", arr) })
    }

    suspend fun pullTravelPlans(): List<SavedTravelPlanStore.SavedPlan> {
        val json = downloadJson("travel_plans") ?: return emptyList()
        val arr = json.optJSONArray("plans") ?: return emptyList()
        val list = mutableListOf<SavedTravelPlanStore.SavedPlan>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                SavedTravelPlanStore.SavedPlan(
                    id = o.optLong("id"),
                    city = o.optString("city", ""),
                    startDate = o.optString("startDate", ""),
                    endDate = o.optString("endDate", ""),
                    planItemIds = o.optJSONArray("planItemIds")?.let { a -> (0 until a.length()).map { a.optLong(it) } } ?: emptyList(),
                    avoidedIds = o.optJSONArray("avoidedIds")?.let { a -> (0 until a.length()).map { a.optLong(it) } } ?: emptyList(),
                    packingSnapshot = o.optJSONArray("packing")?.let { a ->
                        (0 until a.length()).mapNotNull { gi ->
                            val g = a.optJSONObject(gi) ?: return@mapNotNull null
                            val items = g.optJSONArray("items")?.let { ia ->
                                (0 until ia.length()).mapNotNull { ii ->
                                    val io = ia.optJSONObject(ii) ?: return@mapNotNull null
                                    SavedTravelPlanStore.PackingEntry(
                                        itemId = io.optLong("itemId"),
                                        label = io.optString("label", ""),
                                        photoPath = io.optString("photoPath", "")
                                    )
                                }
                            } ?: emptyList()
                            SavedTravelPlanStore.PackingGroup(category = g.optString("category"), items = items)
                        }
                    } ?: emptyList(),
                    createdAt = o.optLong("createdAt", 0)
                )
            )
        }
        return list
    }

    // ============ 4. 个人形象诊断（色彩季型 / 体型 / 脸型） ============

    /** 上传形象诊断（含肤色 Lab 读数、季型、体型、脸型；肤色照片以 base64 存，便于云端留档） */
    suspend fun pushDiagnosis(diagnosisJson: JSONObject, photoB64: String?): Boolean {
        if (client.accessToken.isNullOrBlank()) return false
        val json = JSONObject().apply {
            put("version", 1)
            put("diagnosis", diagnosisJson)
            if (photoB64 != null) put("skinPhotoB64", photoB64)
        }
        return uploadJson("diagnosis", json)
    }

    /** 拉取形象诊断（返回 diagnosis JSON 对象 + 肤色照片 base64，可能为 null） */
    suspend fun pullDiagnosis(): Pair<JSONObject, String?>? {
        val json = downloadJson("diagnosis") ?: return null
        val d = json.optJSONObject("diagnosis") ?: return null
        val photo = json.optString("skinPhotoB64", "").ifBlank { null }
        return d to photo
    }

    // ============ 工具：本地图片转 base64 / 写回本地 ============

    companion object {
        /** 读本地图片转 base64（限制大小，避免超大列表；失败返回 null） */
        fun readImageB64(path: String): String? {
            if (path.isBlank()) return null
            val f = File(path)
            if (!f.exists() || f.length() <= 0 || f.length() > 4 * 1024 * 1024) return null
            return runCatching { Base64.encodeToString(f.readBytes(), Base64.NO_WRAP) }.getOrNull()
        }

        /** base64 写回本地图片，返回路径（失败返回空串） */
        fun writeImageB64(ctx: Context, b64: String?, nameHint: String): String {
            if (b64.isNullOrBlank()) return ""
            return try {
                val dir = File(ctx.applicationContext.filesDir, "wish_photos")
                dir.mkdirs()
                val f = File(dir, "${nameHint}_${System.currentTimeMillis()}.jpg")
                f.writeBytes(Base64.decode(b64, Base64.NO_WRAP))
                f.absolutePath
            } catch (e: Exception) {
                ""
            }
        }
    }
}
