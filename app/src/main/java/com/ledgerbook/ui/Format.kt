package com.ledgerbook.ui

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

fun monthKey(ym: YearMonth): String = ym.format(MONTH_FMT)

/** 129900 分 -> "¥1,299.00" */
fun formatMoney(cents: Long): String {
    val neg = cents < 0
    val v = if (neg) -cents else cents
    val body = String.format(Locale.CHINA, "¥%,d.%02d", v / 100, v % 100)
    return if (neg) "-$body" else body
}

/** 129900 分 -> "1,299.00"，不带符号，用于列表右侧。 */
fun formatNumber(cents: Long): String {
    val v = if (cents < 0) -cents else cents
    return String.format(Locale.CHINA, "%,d.%02d", v / 100, v % 100)
}

/** 键盘输入 -> 分。允许 "12"、"12."、"12.3"、"12.34"。 */
fun parseCents(input: String): Long {
    if (input.isBlank()) return 0L
    val parts = input.split(".")
    val yuan = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return 0L
    val fen = if (parts.size > 1) (parts[1] + "00").take(2).toLongOrNull() ?: 0L else 0L
    return yuan * 100 + fen
}

/** 分 -> 回填键盘的字符串 */
fun centsToInput(cents: Long): String {
    val yuan = cents / 100
    val fen = cents % 100
    return if (fen == 0L) yuan.toString() else String.format(Locale.CHINA, "%d.%02d", yuan, fen)
}

private val WEEK_CN = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 2026-11-29 -> "11月29日 周六" */
fun dayLabel(day: String, withYear: Boolean = false): String {
    val d = runCatching { LocalDate.parse(day) }.getOrNull() ?: return day
    val md = "${d.monthValue}月${d.dayOfMonth}日"
    val wk = WEEK_CN[d.dayOfWeek.value - 1]
    return if (withYear) "${d.year}年$md $wk" else "$md $wk"
}

fun todayString(): String = LocalDate.now().toString()

/** 2026-11 -> "2026年11月" */
fun monthLabel(ym: YearMonth): String = "${ym.year}年${ym.monthValue}月"

/** 分类色板：按分类名散列取色，保证同一分类颜色稳定。 */
private val CAT_PALETTE = listOf(
    0xFF5B8D6E, 0xFFD08C60, 0xFF6C8EBF, 0xFFB4666B, 0xFF8A7BB0,
    0xFF4F9C99, 0xFFC9A227, 0xFF7A9A4E, 0xFFB07AA1, 0xFF87929C
)

fun catColor(name: String): Long {
    var h = 0
    for (ch in name) h = (h * 31 + ch.code) and 0x7FFFFFFF
    return CAT_PALETTE[h % CAT_PALETTE.size]
}
