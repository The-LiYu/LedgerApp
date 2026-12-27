package com.ledgerbook.voice

import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import java.time.LocalDate

internal data class SentenceDraft(val fields: ParsedVoice, val usedAi: Boolean)

private val invalidNumber = Regex("""[0-9]{10}|[.点][0-9零〇一二两三四五六七八九]{3}|[-−负]\s*[0-9零〇一二两三四五六七八九十百千万]|\d[,，]\d""")

/** Only local rules determine amount, type, date and note. One sentence, one draft. */
internal fun sentenceDraft(
    text: String,
    expenses: List<String>,
    incomes: List<String>,
    catalog: Map<String, String> = emptyMap(),
    today: LocalDate = LocalDate.now()
): SentenceDraft? {
    if (text.length !in 1..120 || invalidNumber.containsMatchIn(text)) return null
    val local = parseVoice(text, expenses, incomes, today, requireSingleAmount = true)
    val allowed = if (local.type == TYPE_INCOME) incomes else expenses
    if (!local.amountFound || local.amountCents !in 1L..99_999_999_999L ||
        local.category !in allowed || local.category.length !in 1..20 ||
        local.note.length > 40 || LocalDate.parse(local.day).toString() != local.day
    ) return null

    // Don't override a custom category or invent a category the user has hidden.
    val suggestion = if (local.type == TYPE_EXPENSE && local.category == "其他") {
        catalog.filterKeys { text.contains(it) }.values.distinct().singleOrNull()
            ?.takeIf { it in expenses && it != "其他" }
    } else null
    return if (suggestion != null) SentenceDraft(local.copy(category = suggestion), true)
    else SentenceDraft(local, false)
}
