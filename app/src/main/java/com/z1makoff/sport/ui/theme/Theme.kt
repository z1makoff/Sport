package com.z1makoff.sport.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFFFF6B2C)
val Ahead = Color(0xFF3DDC84)
val Behind = Color(0xFFFF5A5F)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1A0A00),
    primaryContainer = Color(0xFF3B1D10),
    onPrimaryContainer = Color(0xFFFFC8AE),
    secondary = Color(0xFF9FB3C8),
    onSecondary = Color(0xFF101923),
    secondaryContainer = Color(0xFF263242),
    onSecondaryContainer = Color(0xFFE8EDF3),
    tertiary = Ahead,
    onTertiary = Color(0xFF042111),
    tertiaryContainer = Color(0xFF123624),
    onTertiaryContainer = Color(0xFFA7F3C8),
    background = Color(0xFF0F1319),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F1319),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1A212B),
    onSurfaceVariant = Color(0xFF98A4B3),
    surfaceContainerLowest = Color(0xFF0B0E13),
    surfaceContainerLow = Color(0xFF141A22),
    surfaceContainer = Color(0xFF1A212B),
    surfaceContainerHigh = Color(0xFF222B37),
    surfaceContainerHighest = Color(0xFF2B3645),
    outline = Color(0xFF3A4555),
    outlineVariant = Color(0xFF27313F),
    error = Behind,
    onError = Color(0xFF2A0709),
)

@Composable
fun SportTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
