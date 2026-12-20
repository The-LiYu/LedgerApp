package com.ledgerbook.ui

import com.ledgerbook.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {
    @Test fun systemModeFollowsSystemSetting() {
        assertTrue(isDarkTheme(ThemeMode.SYSTEM, true))
        assertFalse(isDarkTheme(ThemeMode.SYSTEM, false))
    }

    @Test fun explicitModeOverridesSystemSetting() {
        assertFalse(isDarkTheme(ThemeMode.LIGHT, true))
        assertTrue(isDarkTheme(ThemeMode.DARK, false))
    }

    @Test fun unknownStoredKeyFallsBackToSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.of(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.of("unknown"))
        assertEquals(ThemeMode.DARK, ThemeMode.of("dark"))
    }
}
