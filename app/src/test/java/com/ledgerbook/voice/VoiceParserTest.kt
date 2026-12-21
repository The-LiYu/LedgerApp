package com.ledgerbook.voice

import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VoiceParserTest {

    private val today = LocalDate.of(2026, 12, 21) // 周一
    private val expenseCats = listOf("餐饮", "交通", "购物", "居住", "娱乐", "医疗", "学习", "其他")
    private val incomeCats = listOf("工资", "生活费", "兼职", "理财", "红包", "其他")

    private fun parse(text: String, expense: List<String> = expenseCats, income: List<String> = incomeCats) =
        parseVoice(text, expense, income, today)

    @Test
    fun `昨天午饭花了25`() {
        val r = parse("昨天午饭花了25")
        assertEquals(TYPE_EXPENSE, r.type)
        assertEquals(2500L, r.amountCents)
        assertEquals("餐饮", r.category)
        assertEquals("2026-12-20", r.day)
        assertEquals("午饭", r.note)
        assertTrue(r.amountFound)
    }

    @Test
    fun `今天打车二十五块五`() {
        val r = parse("今天打车花了二十五块五")
        assertEquals(TYPE_EXPENSE, r.type)
        assertEquals(2550L, r.amountCents)
        assertEquals("交通", r.category)
        assertEquals("2026-12-21", r.day)
        assertEquals("打车", r.note)
    }

    @Test
    fun `工资到账8000`() {
        val r = parse("工资到账8000")
        assertEquals(TYPE_INCOME, r.type)
        assertEquals(800000L, r.amountCents)
        assertEquals("工资", r.category)
        assertEquals("2026-12-21", r.day)
    }

    @Test
    fun `前天超市买东西120元`() {
        val r = parse("前天逛超市买东西120元")
        assertEquals(12000L, r.amountCents)
        assertEquals("购物", r.category)
        assertEquals("2026-12-19", r.day)
    }

    @Test
    fun `收到红包两百块`() {
        val r = parse("收到红包两百块")
        assertEquals(TYPE_INCOME, r.type)
        assertEquals(20000L, r.amountCents)
        assertEquals("红包", r.category)
    }

    @Test
    fun `早餐五块`() {
        val r = parse("早餐五块")
        assertEquals(500L, r.amountCents)
        assertEquals("餐饮", r.category)
    }

    @Test
    fun `奶茶18块5`() {
        val r = parse("今天买奶茶18块5")
        assertEquals(1850L, r.amountCents)
        assertEquals("餐饮", r.category)
        assertEquals("奶茶", r.note)
    }

    @Test
    fun `五毛`() {
        val r = parse("停车五毛")
        assertEquals(50L, r.amountCents)
    }

    @Test
    fun `自定义分类按名字匹配`() {
        val r = parse("宠物粮食50", expense = listOf("餐饮", "宠物", "其他"))
        assertEquals("宠物", r.category)
        assertEquals(5000L, r.amountCents)
    }

    @Test
    fun `没有金额`() {
        val r = parse("今天天气不错")
        assertFalse(r.amountFound)
    }

    @Test
    fun `智能一类的词不误判成金额`() {
        val r = parse("帮我记一笔")
        assertFalse(r.amountFound)
    }

    @Test
    fun `中文数字转换`() {
        assertEquals(25, cnToInt("二十五"))
        assertEquals(105, cnToInt("一百零五"))
        assertEquals(120, cnToInt("一百二"))
        assertEquals(2000, cnToInt("两千"))
        assertEquals(15, cnToInt("十五"))
    }

    @Test
    fun `星期几`() {
        // today 是周一，上周五 = 12-18；本周日 12-20
        assertEquals("2026-12-18", parse("上周五吃饭30").day)
        assertEquals("2026-12-20", parse("周日吃饭30").day)
    }

    @Test
    fun `月日`() {
        assertEquals("2026-12-01", parse("12月1日吃饭30").day)
        // 比今天晚一天以上，按去年算
        assertEquals("2025-12-30", parse("12月30日吃饭30").day)
    }
}
