package com.ledgerbook.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class FormatTest {
    @Test fun formatMoneyPositive() {
        assertEquals("¥1,299.00", formatMoney(129900))
        assertEquals("¥0.05", formatMoney(5))
    }

    @Test fun formatMoneyNegative() {
        assertEquals("-¥12.34", formatMoney(-1234))
    }

    @Test fun formatNumberDropsSign() {
        assertEquals("1,299.00", formatNumber(-129900))
    }

    @Test fun parseCentsHandlesPartialInput() {
        assertEquals(1200L, parseCents("12"))
        assertEquals(1200L, parseCents("12."))
        assertEquals(1230L, parseCents("12.3"))
        assertEquals(1234L, parseCents("12.34"))
        assertEquals(0L, parseCents(""))
        assertEquals(0L, parseCents("abc"))
    }

    @Test fun parseCentsTruncatesExtraDecimals() {
        assertEquals(1234L, parseCents("12.345"))
    }

    @Test fun centsToInputRoundTrip() {
        assertEquals("12", centsToInput(1200))
        assertEquals("12.30", centsToInput(1230))
        assertEquals("0.05", centsToInput(5))
    }

    @Test fun monthKeyAndLabel() {
        val ym = YearMonth.of(2026, 11)
        assertEquals("2026-11", monthKey(ym))
        assertEquals("2026年11月", monthLabel(ym))
    }

    @Test fun dayLabelFormatsDate() {
        assertEquals("11月29日 周日", dayLabel("2026-11-29"))
        assertEquals("2026年11月29日 周日", dayLabel("2026-11-29", withYear = true))
        assertEquals("bad", dayLabel("bad"))
    }

    @Test fun catColorIsStable() {
        assertEquals(catColor("餐饮"), catColor("餐饮"))
        assertEquals(catColor("交通"), catColor("交通"))
    }
}
