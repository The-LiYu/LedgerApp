package com.ledgerbook.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E6B4F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEBD8),
    onPrimaryContainer = Color(0xFF07271A),
    secondary = Color(0xFF4F6355),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3E8D8),
    onSecondaryContainer = Color(0xFF0C1F16),
    background = Color(0xFFF6F8F4),
    onBackground = Color(0xFF181C19),
    surface = Color(0xFFFCFDF9),
    onSurface = Color(0xFF181C19),
    surfaceVariant = Color(0xFFE1E7E0),
    onSurfaceVariant = Color(0xFF414A43),
    error = Color(0xFFB3261E),
    outline = Color(0xFF717A72)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9BD4B2),
    onPrimary = Color(0xFF00391F),
    primaryContainer = Color(0xFF175236),
    onPrimaryContainer = Color(0xFFB7F0CC),
    secondary = Color(0xFFB7CCBC),
    onSecondary = Color(0xFF223529),
    background = Color(0xFF101410),
    onBackground = Color(0xFFE0E4DE),
    surface = Color(0xFF161A16),
    onSurface = Color(0xFFE0E4DE),
    surfaceVariant = Color(0xFF414A43),
    onSurfaceVariant = Color(0xFFC0C9C1),
    error = Color(0xFFF2B8B5),
    outline = Color(0xFF8B948C)
)

@Composable
fun LedgerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}
