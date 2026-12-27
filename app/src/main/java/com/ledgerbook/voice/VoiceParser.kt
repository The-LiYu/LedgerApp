package com.ledgerbook.voice

import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import java.time.LocalDate

/** 语音识别的解析结果。amountFound 为 false 时其余字段只是兜底值。 */
data class ParsedVoice(
    val type: Int,
    val amountCents: Long,
    val category: String,
    val day: String,
    val note: String,
    val amountFound: Boolean
)

/** 把一句口语（如「昨天午饭花了25」）解析成账目字段。纯本地规则，不联网。 */
fun parseVoice(
    raw: String,
    expenseCategories: List<String>,
    incomeCategories: List<String>,
    today: LocalDate = LocalDate.now(),
    requireSingleAmount: Boolean = false
): ParsedVoice {
    val text = raw.trim()
    val type = detectType(text)
    val cats = if (type == TYPE_INCOME) incomeCategories else expenseCategories

    val dateHit = extractDate(text, today)
    val noDate = if (dateHit != null) text.replaceRange(dateHit.range, " ") else text
    val day = dateHit?.day ?: today.toString()

    val amountHit = extractAmount(noDate)
    val noAmount = if (amountHit != null) noDate.replaceRange(amountHit.range, " ") else noDate

    // Typed drafts require one unambiguous amount. Keep the speech shortcut permissive.
    val ambiguous = requireSingleAmount && amountHit != null && (
        ARABIC_NUMBER.containsMatchIn(noAmount) || BLOCK_PATTERN.containsMatchIn(noAmount) ||
            JIAO_PATTERN.containsMatchIn(noAmount) ||
            noDate.getOrNull(amountHit.range.last + 1) in listOf('个', '杯', '次', '份', '笔', '年', '月', '日', '号', '天')
        )
    return ParsedVoice(
        type = type,
        amountCents = amountHit?.cents ?: 0L,
        category = matchCategory(noDate, cats),
        day = day,
        note = cleanNote(noAmount),
        amountFound = amountHit != null && amountHit.cents > 0L && !ambiguous
    )
}

// ---------- 收支类型 ----------

private val INCOME_WORDS = listOf(
    "工资", "薪水", "发薪", "收入", "赚了", "赚到", "进账", "到账",
    "生活费", "兼职", "外快", "副业", "理财", "利息", "分红",
    "红包", "奖金", "报销", "退款", "压岁钱"
)

private fun detectType(text: String): Int =
    if (INCOME_WORDS.any { text.contains(it) }) TYPE_INCOME else TYPE_EXPENSE

// ---------- 日期 ----------

private data class DateHit(val day: String, val range: IntRange)

private val WEEKDAY_INDEX = mapOf(
    '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '日' to 7, '天' to 7
)

private fun extractDate(text: String, today: LocalDate): DateHit? {
    val relative = listOf(
        "大前天" to -3, "前天" to -2, "昨天" to -1, "昨日" to -1,
        "今天" to 0, "今日" to 0, "明天" to 1, "后天" to 2
    )
    for ((word, offset) in relative) {
        val idx = text.indexOf(word)
        if (idx >= 0) {
            return DateHit(today.plusDays(offset.toLong()).toString(), idx until idx + word.length)
        }
    }

    Regex("""(\d{1,2})\s*天前""").find(text)?.let { m ->
        val n = m.groupValues[1].toLongOrNull() ?: return@let
        return DateHit(today.minusDays(n).toString(), m.range)
    }
    Regex("""([一二两三四五六七八九十]+)\s*天前""").find(text)?.let { m ->
        val n = cnToInt(m.groupValues[1]) ?: return@let
        return DateHit(today.minusDays(n.toLong()).toString(), m.range)
    }

    Regex("""(上)?(?:周|星期|礼拜)([一二三四五六日天])""").find(text)?.let { m ->
        val target = WEEKDAY_INDEX[m.groupValues[2][0]] ?: return@let
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val base = if (m.groupValues[1].isNotEmpty()) monday.minusWeeks(1) else monday
        var date = base.plusDays((target - 1).toLong())
        if (m.groupValues[1].isEmpty() && date.isAfter(today)) date = date.minusWeeks(1)
        return DateHit(date.toString(), m.range)
    }
    Regex("""(\d{1,2})月(\d{1,2})[日号]""").find(text)?.let { m ->
        val month = m.groupValues[1].toIntOrNull() ?: return@let
        val day = m.groupValues[2].toIntOrNull() ?: return@let
        val date = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return@let
        val adjusted = if (date.isAfter(today.plusDays(1))) date.minusYears(1) else date
        return DateHit(adjusted.toString(), m.range)
    }
    return null
}

// ---------- 金额 ----------

private data class AmountHit(val cents: Long, val range: IntRange)

private val CN_DIGIT = mapOf(
    '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
    '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
)

private val CN_UNIT = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000)

/** 「二十五」「一百零五」「两千三」转整数。 */
internal fun cnToInt(s: String): Int? {
    if (s.isEmpty()) return null
    var total = 0
    var num = 0
    var lastUnit = 1
    var zero = false
    for (ch in s) {
        if (ch == '零' || ch == '〇') {
            num = 0
            zero = true
            continue
        }
        val d = CN_DIGIT[ch]
        if (d != null) {
            num = d
            continue
        }
        val u = CN_UNIT[ch] ?: return null
        if (u == 10000) {
            total = (total + num) * 10000
            num = 0
            lastUnit = 10000
            zero = false
            continue
        }
        if (num == 0 && u == 10 && total == 0 && !zero) num = 1 // 「十五」
        total += num * u
        num = 0
        lastUnit = u
        zero = false
    }
    if (num > 0) {
        total += if (zero) num else num * (lastUnit / 10).coerceAtLeast(1)
    }
    return total
}

/** 数字 token（支持中文数字、阿拉伯数字和小数）转分。 */
private fun tokenToCents(token: String): Long? {
    val sep = token.indexOfFirst { it == '.' || it == '点' }
    if (sep >= 0) {
        val yuan = parseInteger(token.substring(0, sep)) ?: return null
        val frac = token.substring(sep + 1)
        if (frac.isEmpty()) return yuan * 100
        val jiao = CN_DIGIT[frac[0]] ?: frac[0].digitToIntOrNull() ?: 0
        val fen = if (frac.length > 1) (CN_DIGIT[frac[1]] ?: frac[1].digitToIntOrNull() ?: 0) else 0
        return yuan * 100L + jiao * 10L + fen
    }
    val yuan = parseInteger(token) ?: return null
    return yuan * 100L
}

private fun parseInteger(token: String): Long? {
    if (token.isEmpty()) return null
    if (token.all { it.isDigit() }) return token.toLongOrNull()
    return cnToInt(token)?.toLong()
}

private fun digitValue(ch: Char?): Int {
    if (ch == null) return 0
    return CN_DIGIT[ch] ?: ch.digitToIntOrNull() ?: 0
}

private val NUM_TOKEN = """[0-9零〇一二两三四五六七八九十百千万]+(?:[.点][0-9零〇一二两三四五六七八九]+)?"""

private val BLOCK_PATTERN = Regex(
    """($NUM_TOKEN)\s*(?:块|元|圆)\s*(?:钱)?\s*(?:([0-9零〇一二两三四五六七八九])\s*(?:毛|角)?)?\s*(?:([0-9零〇一二两三四五六七八九])\s*分?)?"""
)

private val JIAO_PATTERN = Regex(
    """([0-9零〇一二两三四五六七八九十百]+)\s*(?:毛|角)\s*(?:([0-9零〇一二两三四五六七八九])\s*分?)?"""
)

private val ARABIC_NUMBER = Regex("""\d+(?:\.\d+)?""")
private val CN_NUMBER = Regex("""[零〇一二两三四五六七八九十百千万]+""")
private val NON_AMOUNT_AFTER = setOf('笔', '下', '起', '次', '个', '天', '号', '月', '日', '年', '点', '分')

private fun extractAmount(text: String): AmountHit? {
    BLOCK_PATTERN.find(text)?.let { m ->
        val token = m.groupValues[1]
        val base = tokenToCents(token) ?: return@let
        val hasDecimal = token.any { it == '.' || it == '点' }
        val cents = if (hasDecimal) {
            base
        } else {
            base + digitValue(m.groupValues[2].firstOrNull()) * 10L + digitValue(m.groupValues[3].firstOrNull())
        }
        if (cents > 0L) return AmountHit(cents, m.range)
    }

    JIAO_PATTERN.find(text)?.let { m ->
        val jiao = parseInteger(m.groupValues[1]) ?: return@let
        val fen = digitValue(m.groupValues[2].firstOrNull())
        val cents = jiao * 10L + fen
        if (cents > 0L) return AmountHit(cents, m.range)
    }

    // 没有单位：优先阿拉伯数字，取最后一个；没有再看中文数字
    ARABIC_NUMBER.findAll(text).lastOrNull()?.let { m ->
        val cents = tokenToCents(m.value) ?: return@let
        if (cents > 0L) return AmountHit(cents, m.range)
    }

    val cnRun = CN_NUMBER.findAll(text).lastOrNull { m ->
        val before = text.getOrNull(m.range.first - 1)
        val after = text.getOrNull(m.range.last + 1)
        before != '第' && before != '记' && (after == null || after !in NON_AMOUNT_AFTER)
    }
    if (cnRun != null) {
        val cents = tokenToCents(cnRun.value) ?: return null
        if (cents > 0L) return AmountHit(cents, cnRun.range)
    }
    return null
}

// ---------- 分类 ----------

private val EXPENSE_KEYWORDS = listOf(
    "餐饮" to listOf(
        "早餐", "午饭", "午餐", "晚饭", "晚餐", "夜宵", "宵夜", "外卖", "奶茶", "咖啡",
        "饮料", "零食", "水果", "火锅", "烧烤", "吃饭", "吃", "饭", "餐", "面", "早点", "买菜"
    ),
    "交通" to listOf(
        "公交", "地铁", "打车", "出租", "滴滴", "高铁", "火车", "机票", "飞机", "加油",
        "油费", "停车", "单车", "车费", "路费", "过路费", "交通"
    ),
    "购物" to listOf(
        "淘宝", "京东", "拼多多", "网购", "衣服", "裤子", "鞋", "超市", "日用品", "快递", "东西", "购物"
    ),
    "居住" to listOf("房租", "水电", "水费", "电费", "燃气", "物业", "宽带", "话费", "居住"),
    "娱乐" to listOf("游戏", "电影", "ktv", "娱乐", "会员", "旅游", "门票", "健身", "唱歌", "剧本杀"),
    "医疗" to listOf("医院", "看病", "挂号", "体检", "医疗", "门诊", "住院", "买药", "药"),
    "学习" to listOf("课程", "学费", "培训", "考试", "文具", "学习", "资料", "书")
)

private val INCOME_KEYWORDS = listOf(
    "工资" to listOf("工资", "薪水", "发薪", "奖金"),
    "生活费" to listOf("生活费", "家里给"),
    "兼职" to listOf("兼职", "外快", "副业"),
    "理财" to listOf("理财", "利息", "分红", "基金", "股票"),
    "红包" to listOf("红包", "压岁钱")
)

private fun matchCategory(text: String, categories: List<String>): String {
    var best: String? = null
    var bestLen = 0
    fun consider(category: String, keyword: String) {
        if (keyword.isNotEmpty() && text.contains(keyword, ignoreCase = true) && keyword.length > bestLen) {
            best = category
            bestLen = keyword.length
        }
    }
    val keywordTable = EXPENSE_KEYWORDS + INCOME_KEYWORDS
    for (cat in categories) consider(cat, cat)
    for ((cat, words) in keywordTable) {
        if (cat !in categories) continue
        for (w in words) consider(cat, w)
    }
    if (best != null) return best!!
    if ("其他" in categories) return "其他"
    return categories.firstOrNull() ?: ""
}

// ---------- 备注 ----------

private val FILLER_PATTERNS = listOf(
    Regex("""帮我(记一?笔|记一下|记个账)?|给我(记一?笔|记一下)?|记一?笔账?|记一下|记个账|记账"""),
    Regex("""花费了?|花了|用掉了?|用了|支付了?|付了|消费了?|购买了?|买了?|支出|收入|收到|进账|到账"""),
    Regex("""一共|总共|共计|大概|大约|左右|合计"""),
    Regex("""块钱|元钱|钱""")
)

private fun cleanNote(text: String): String {
    var s = text
    for (p in FILLER_PATTERNS) s = p.replace(s, " ")
    s = s.replace(Regex("""[，,。.！!？?、:：;；]+"""), " ")
    s = s.replace(Regex("""\s+"""), " ").trim()
    return s.take(40)
}
