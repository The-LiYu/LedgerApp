package com.ledgerbook.ui

data class Category(val name: String, val emoji: String)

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

fun emojiOf(category: String): String =
    (EXPENSE_CATEGORIES + INCOME_CATEGORIES)
        .firstOrNull { it.name == category }?.emoji ?: "🏷"
