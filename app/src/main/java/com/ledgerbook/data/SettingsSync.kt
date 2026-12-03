package com.ledgerbook.data

import android.content.Context
import org.json.JSONObject

/**
 * 同步用的「设置」整份快照：分类（自定义 / 排序 / 隐藏名单）+ 月预算。
 *
 * 这些数据存在各自的 SharedPreferences 里，改动时 CategoryStore / BudgetStore 会调
 * [touch] 把 updated_at 推到当前时间；同步时整份 JSON 按 updated_at 做
 * last-write-wins（同一个人用，整份覆盖比逐字段合并简单，也不会拼出怪异状态）。
 */
object SettingsSync {
    private const val PREFS = "ledger_settings_sync"
    private const val KEY_TS = "updated_at"
    private val CATEGORY_TYPES = listOf("expense", "income")
    private val CATEGORY_FIELDS = listOf("custom", "order", "hidden")

    fun localUpdatedAt(context: Context): Long {
        val p = prefs(context)
        val saved = p.getLong(KEY_TS, 0L)
        if (saved > 0L) return saved
        // 2.1 之前就改过分类/预算的老数据没有时间戳：当成「刚刚改过」，
        // 免得第一次同步时被另一台设备的出厂设置覆盖
        if (hasContent(context)) {
            val now = System.currentTimeMillis()
            p.edit().putLong(KEY_TS, now).apply()
            return now
        }
        return 0L
    }

    /** 本地设置改过了：记下时间，下次同步会把这整份推上去。 */
    fun touch(context: Context) {
        prefs(context).edit().putLong(KEY_TS, System.currentTimeMillis()).apply()
    }

    fun snapshot(context: Context): JSONObject = JSONObject().apply {
        put("app", "ledgerbook")
        put("kind", "settings")
        put("version", 1)
        put("updated_at", localUpdatedAt(context))
        put("budget", BudgetStore(context).monthly())
        put("categories", CategoryStore(context).exportState())
    }

    /** 用云端那份覆盖本地，并把修改时间对齐到云端的值（下次不会又把它当本地新改动推回去）。 */
    fun apply(context: Context, remote: JSONObject) {
        if (remote.has("budget")) BudgetStore(context).importRaw(remote.optLong("budget", 0L))
        remote.optJSONObject("categories")?.let { CategoryStore(context).importState(it) }
        prefs(context).edit()
            .putLong(KEY_TS, remote.optLong("updated_at", 0L))
            .apply()
    }

    /** 这份快照是不是「什么都没改过」（新装机器的默认状态）——这种不往云端推。 */
    fun isEmpty(snapshot: JSONObject): Boolean {
        if (snapshot.optLong("budget", 0L) != 0L) return false
        val cats = snapshot.optJSONObject("categories") ?: return true
        for (type in CATEGORY_TYPES) {
            val part = cats.optJSONObject(type) ?: continue
            if (CATEGORY_FIELDS.any { part.optString(it, "").isNotEmpty() }) return false
        }
        return true
    }

    private fun hasContent(context: Context): Boolean {
        if (BudgetStore(context).monthly() != 0L) return true
        val cats = CategoryStore(context).exportState()
        for (type in CATEGORY_TYPES) {
            val part = cats.optJSONObject(type) ?: continue
            if (CATEGORY_FIELDS.any { part.optString(it, "").isNotEmpty() }) return true
        }
        return false
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
