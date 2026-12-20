package com.ledgerbook.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ledgerbook.data.ThemeMode

/**
 * 配色走「纸张 + 墨绿 + 一点陶土色」：底色不是纯白，卡片比底色更亮一层，
 * 强调色只留给「收入 / 可点的主行动」，陶土色只用来做支出与金额的弱强调。
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF2C6A4D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5EBD9),
    onPrimaryContainer = Color(0xFF06251A),
    secondary = Color(0xFF55645A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE7DA),
    onSecondaryContainer = Color(0xFF16201A),
    tertiary = Color(0xFFA9683F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6DDC8),
    onTertiaryContainer = Color(0xFF2D1606),
    background = Color(0xFFF4F1E8),
    onBackground = Color(0xFF1A1C18),
    surface = Color(0xFFFDFBF4),
    onSurface = Color(0xFF1A1C18),
    surfaceVariant = Color(0xFFE8E4D8),
    onSurfaceVariant = Color(0xFF4A4E43),
    outline = Color(0xFF6F7468),
    outlineVariant = Color(0xFFD8D3C5),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FD5B4),
    onPrimary = Color(0xFF00391F),
    primaryContainer = Color(0xFF1B4A33),
    onPrimaryContainer = Color(0xFFBCF0CE),
    secondary = Color(0xFFBCC9BE),
    onSecondary = Color(0xFF223029),
    secondaryContainer = Color(0xFF33403A),
    onSecondaryContainer = Color(0xFFD8E6DB),
    tertiary = Color(0xFFE3B292),
    onTertiary = Color(0xFF4A2409),
    tertiaryContainer = Color(0xFF3F2A16),
    onTertiaryContainer = Color(0xFFF7DCC4),
    background = Color(0xFF12140F),
    onBackground = Color(0xFFE2E4DA),
    surface = Color(0xFF191C15),
    onSurface = Color(0xFFE2E4DA),
    surfaceVariant = Color(0xFF3E4438),
    onSurfaceVariant = Color(0xFFC4CAB8),
    outline = Color(0xFF8C9284),
    outlineVariant = Color(0xFF3E4438),
    error = Color(0xFFF2B8B5)
)

/** 三个圆角角色：小控件 12 / 卡片 18 / 大面板 26。只有可点或成块的东西才圆。 */
private val LedgerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

internal fun isDarkTheme(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun LedgerTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDarkTheme(mode, isSystemInDarkTheme())) DarkColors else LightColors,
        shapes = LedgerShapes,
        content = content
    )
}
