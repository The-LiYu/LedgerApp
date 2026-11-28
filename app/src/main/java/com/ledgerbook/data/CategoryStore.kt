package com.ledgerbook.data

import android.content.Context
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.ui.Category
import org.json.JSONArray

/**
 * 自定义分类：按「支出 / 收入」分开存，落在 SharedPreferences 里的一串名字。
 * 只存名字，统一用一个中性 emoji 🏷，避免让用户去挑图标。
 * 预置分类仍然是写死的（见 ui/Categories.kt），这里只增补用户自己加的那些。
 */
class CategoryStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun names(type: Int): List<String> {
        val raw = prefs.getString(key(type), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun custom(type: Int): List<Category> = names(type).map { Category(it, EMOJI) }

    /** 加一个分类；返回 null 表示成功，否则返回给用户看的错误原因。 */
    fun add(type: Int, rawName: String): String? {
        val name = rawName.trim()
        if (name.isEmpty()) return "名字不能为空"
        if (name.length > 8) return "名字最多 8 个字"
        val list = names(type).toMutableList()
        if (list.any { it == name }) return "这个分类已经有了"
        list.add(name)
        save(type, list)
        return null
    }

    fun remove(type: Int, name: String) {
        save(type, names(type).filterNot { it == name })
    }

    private fun save(type: Int, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(key(type), arr.toString()).apply()
    }

    private fun key(type: Int) =
        if (type == TYPE_EXPENSE) "expense" else if (type == TYPE_INCOME) "income" else "other"

    companion object {
        private const val PREFS = "ledger_custom_categories"
        const val EMOJI = "🏷"
    }
}
