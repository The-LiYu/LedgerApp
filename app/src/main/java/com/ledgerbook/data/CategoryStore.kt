package com.ledgerbook.data

import android.content.Context
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.ui.Category
import com.ledgerbook.ui.EMOJI_DEFAULT
import org.json.JSONArray
import org.json.JSONObject

/**
 * 分类的自定义部分：名字 + 图标 + 排序，按「支出 / 收入」分开存。
 *
 * 存储结构（SharedPreferences）：
 *  - `custom_expense` / `custom_income`：JSON 数组，元素是 {"n": 名字, "e": 图标}
 *  - `order_expense` / `order_income`：JSON 字符串数组，记录「预置 + 自定义」整张表的顺序
 *
 * 老版本只存过名字数组，读取时兼容：元素是字符串就当成名字、图标用 🏷。
 * 排序作用在「预置 + 自定义」合并后的整张表上，所以预置分类也能上下挪，只是不能删。
 */
class CategoryStore(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- 读 ----------

    fun custom(type: Int): List<Category> {
        val raw = prefs.getString(customKey(type), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                when (val item = arr.opt(i)) {
                    is String -> item.trim().takeIf { it.isNotEmpty() }
                        ?.let { Category(it, EMOJI_DEFAULT) }

                    is JSONObject -> {
                        val name = item.optString("n").trim()
                        if (name.isEmpty()) null
                        else Category(name, item.optString("e", EMOJI_DEFAULT).ifEmpty { EMOJI_DEFAULT })
                    }

                    else -> null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 预置 + 自定义，按用户保存的顺序排好；没排到的名字接在末尾。 */
    fun merged(type: Int, presets: List<Category>): List<Category> {
        // 预置分类也可以删，删掉的记在 hidden 里，这里过滤掉；自定义不受影响
        val hidden = hidden(type)
        val base = presets.filterNot { it.name in hidden } + custom(type)
        val order = order(type)
        if (order.isEmpty()) return base
        val byName = base.associateBy { it.name }
        val ordered = ArrayList<Category>(base.size)
        order.forEach { name -> byName[name]?.let { ordered.add(it) } }
        base.forEach { item -> if (ordered.none { it.name == item.name }) ordered.add(item) }
        return ordered
    }

    /** 某个分类用的图标；自定义优先，其次预置，都没有就给默认。 */
    fun emojiFor(type: Int, name: String, presets: List<Category>): String =
        custom(type).firstOrNull { it.name == name }?.emoji
            ?: presets.firstOrNull { it.name == name }?.emoji
            ?: EMOJI_DEFAULT

    // ---------- 写 ----------

    /** 加一个分类；返回 null 表示成功，否则返回给用户看的错误原因。 */
    fun add(type: Int, rawName: String, emoji: String): String? {
        val name = rawName.trim()
        if (name.isEmpty()) return "名字不能为空"
        if (name.length > 8) return "名字最多 8 个字"
        if (custom(type).any { it.name == name }) return "这个分类已经有了"
        // 之前删掉的预置分类，同名再加回来就当恢复，不再算「隐藏」
        if (name in hidden(type)) saveHidden(type, hidden(type) - name)
        val list = custom(type).toMutableList()
        list.add(Category(name, emoji.ifBlank { EMOJI_DEFAULT }))
        saveCustom(type, list)
        val order = order(type).toMutableList()
        if (!order.contains(name)) order.add(name)
        saveOrder(type, order)
        SettingsSync.touch(app)
        return null
    }

    /** 删除分类：预置的只是隐藏（可恢复），自定义的直接移除；至少留一个分类。 */
    fun remove(type: Int, name: String, presets: List<Category>): String? {
        if (merged(type, presets).size <= 1) return "至少要留一个分类"
        if (presets.any { it.name == name }) {
            saveHidden(type, hidden(type) + name)
            // 顺带清掉同名的自定义，避免「删了又冒出来」
            if (custom(type).any { it.name == name }) {
                saveCustom(type, custom(type).filterNot { it.name == name })
            }
        } else {
            saveCustom(type, custom(type).filterNot { it.name == name })
        }
        saveOrder(type, order(type).filterNot { it == name })
        SettingsSync.touch(app)
        return null
    }

    /** 在合并后的整张表里把某个分类上移（delta = -1）或下移（delta = +1）。 */
    fun move(type: Int, name: String, delta: Int, presets: List<Category>) {
        val list = merged(type, presets).toMutableList()
        val index = list.indexOfFirst { it.name == name }
        val target = index + delta
        if (index < 0 || target < 0 || target >= list.size) return
        val item = list.removeAt(index)
        list.add(target, item)
        saveOrder(type, list.map { it.name })
        SettingsSync.touch(app)
    }

    fun resetOrder(type: Int) {
        prefs.edit().remove(orderKey(type)).apply()
        SettingsSync.touch(app)
    }

    /** 恢复默认：清掉排序和「删掉的预置分类」，回到出厂的整套分类。 */
    fun resetAll(type: Int) {
        prefs.edit().remove(orderKey(type)).remove(hiddenKey(type)).apply()
        SettingsSync.touch(app)
    }

    // ---------- 云端同步：整份状态导出 / 导入 ----------

    /** 支出、收入两套分类的原始存储（自定义、排序、隐藏名单），给同步用。 */
    fun exportState(): JSONObject {
        val out = JSONObject()
        listOf(TYPE_EXPENSE, TYPE_INCOME).forEach { type ->
            val part = JSONObject()
            prefs.getString(customKey(type), null)?.let { part.put("custom", it) }
            prefs.getString(orderKey(type), null)?.let { part.put("order", it) }
            prefs.getString(hiddenKey(type), null)?.let { part.put("hidden", it) }
            out.put(typeName(type), part)
        }
        return out
    }

    /** 用云端那份整体覆盖本地（不碰修改时间，由 SettingsSync 统一管）。 */
    fun importState(state: JSONObject) {
        val edit = prefs.edit()
        listOf(TYPE_EXPENSE, TYPE_INCOME).forEach { type ->
            val part = state.optJSONObject(typeName(type)) ?: return@forEach
            listOf(
                "custom" to customKey(type),
                "order" to orderKey(type),
                "hidden" to hiddenKey(type)
            ).forEach { (field, key) ->
                val value = part.optString(field, "")
                if (value.isEmpty()) edit.remove(key) else edit.putString(key, value)
            }
        }
        edit.apply()
    }

    // ---------- 存 ----------

    private fun order(type: Int): List<String> {
        val raw = prefs.getString(orderKey(type), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveCustom(type: Int, list: List<Category>) {
        val arr = JSONArray()
        list.forEach { c -> arr.put(JSONObject().put("n", c.name).put("e", c.emoji)) }
        prefs.edit().putString(customKey(type), arr.toString()).apply()
    }

    private fun saveOrder(type: Int, names: List<String>) {
        val arr = JSONArray()
        names.forEach { arr.put(it) }
        prefs.edit().putString(orderKey(type), arr.toString()).apply()
    }

    /** 被删除的预置分类名字。 */
    private fun hidden(type: Int): Set<String> {
        val raw = prefs.getString(hiddenKey(type), null) ?: return emptySet()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    private fun saveHidden(type: Int, names: Set<String>) {
        val arr = JSONArray()
        names.forEach { arr.put(it) }
        prefs.edit().putString(hiddenKey(type), arr.toString()).apply()
    }

    private fun customKey(type: Int) = "custom_" + typeName(type)

    private fun orderKey(type: Int) = "order_" + typeName(type)

    private fun hiddenKey(type: Int) = "hidden_" + typeName(type)

    private fun typeName(type: Int) =
        if (type == TYPE_EXPENSE) "expense" else if (type == TYPE_INCOME) "income" else "other"

    companion object {
        private const val PREFS = "ledger_custom_categories"
    }
}
