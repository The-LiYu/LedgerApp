package com.ledgerbook.ui

import com.ledgerbook.data.CategoryStore
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME

data class Category(val name: String, val emoji: String)

/** 没有图标时的兜底（老数据、被删掉的分类等）。 */
const val EMOJI_DEFAULT = "🏷"

val EXPENSE_CATEGORIES = listOf(
    Category("餐饮", "🍜"),
    Category("交通", "🚌"),
    Category("购物", "🛍"),
    Category("居住", "🏠"),
    Category("娱乐", "🎮"),
    Category("医疗", "💊"),
    Category("学习", "📚"),
    Category("其他", "✨")
)

val INCOME_CATEGORIES = listOf(
    Category("工资", "💰"),
    Category("生活费", "🧧"),
    Category("兼职", "💼"),
    Category("理财", "📈"),
    Category("红包", "🎁"),
    Category("其他", "✨")
)

/**
 * 自定义分类的图标缓存。
 * 账单/统计/搜索里只有分类名，没有 Context 去查 SharedPreferences，
 * 所以分类一改动就把「名字 -> 图标」的映射刷到这里，emojiOf 直接读。
 */
object CategoryEmoji {
    private var overrides: Map<String, String> = emptyMap()

    fun reload(store: CategoryStore) {
        val map = HashMap<String, String>()
        listOf(TYPE_EXPENSE, TYPE_INCOME).forEach { type ->
            store.custom(type).forEach { map[it.name] = it.emoji }
        }
        overrides = map
    }

    fun of(name: String): String? = overrides[name]
}

fun emojiOf(category: String): String =
    CategoryEmoji.of(category)
        ?: (EXPENSE_CATEGORIES + INCOME_CATEGORIES).firstOrNull { it.name == category }?.emoji
        ?: EMOJI_DEFAULT
