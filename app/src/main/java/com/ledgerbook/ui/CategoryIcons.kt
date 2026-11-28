package com.ledgerbook.ui

/**
 * 新建分类时可选的图标与「常用分类」快捷项。
 * 快捷项点一下就把名字和图标一起填好，省得每次都手打。
 */
data class EmojiOption(val emoji: String, val label: String)

/** 常用分类快捷项：名字 + 图标，按日常记账最常出现的顺序排。 */
val SUGGESTED_CATEGORIES = listOf(
    EmojiOption("🍿", "零食"),
    EmojiOption("📱", "话费"),
    EmojiOption("🌐", "网费"),
    EmojiOption("🧺", "洗衣"),
    EmojiOption("☕", "咖啡"),
    EmojiOption("📦", "快递"),
    EmojiOption("🍱", "外卖"),
    EmojiOption("🍎", "水果"),
    EmojiOption("🚕", "打车"),
    EmojiOption("💡", "水电"),
    EmojiOption("🚲", "骑行"),
    EmojiOption("🎬", "电影"),
    EmojiOption("🎧", "数码"),
    EmojiOption("👕", "衣物"),
    EmojiOption("🧴", "日用"),
    EmojiOption("💇", "理发"),
    EmojiOption("🐾", "宠物"),
    EmojiOption("🏋", "健身"),
    EmojiOption("📺", "订阅"),
    EmojiOption("📚", "课程"),
    EmojiOption("🎮", "游戏"),
    EmojiOption("💊", "药品"),
    EmojiOption("🅿", "停车"),
    EmojiOption("🛡", "保险"),
    EmojiOption("✈", "旅行"),
    EmojiOption("🎁", "礼物"),
    EmojiOption("🍷", "烟酒"),
    EmojiOption("🧾", "账单")
)

/** 图标选择器里铺的格子，覆盖常见支出/收入场景。 */
val EMOJI_PALETTE = listOf(
    "🍿", "📱", "🌐", "🧺", "☕", "📦", "🍱", "🍎",
    "🚕", "💡", "🚲", "🎬", "🎧", "👕", "🧴", "💇",
    "🐾", "🏋", "📺", "📚", "🎮", "💊", "🅿", "🛡",
    "✈", "🎁", "🍷", "🧾", "🍜", "🚌", "🛍", "🏠",
    "💰", "🧧", "💼", "📈", "🏷", "✨", "🧋", "🎂",
    "🪙", "💳", "🏥", "🛠"
)
