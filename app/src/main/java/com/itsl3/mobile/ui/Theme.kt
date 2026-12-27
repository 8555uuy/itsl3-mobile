package com.itsl3.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ItsL3Colors = darkColorScheme(
    primary = Color(0xFF7BD88F),
    onPrimary = Color(0xFF0B3819),
    primaryContainer = Color(0xFF1C5230),
    onPrimaryContainer = Color(0xFFC8F7D1),
    secondary = Color(0xFFB4D7BE),
    secondaryContainer = Color(0xFF263B2C),
    onSecondaryContainer = Color(0xFFE3F6E7),
    tertiary = Color(0xFFFFB74D),
    background = Color(0xFF0F1318),
    onBackground = Color(0xFFE8EEF4),
    surface = Color(0xFF151B22),
    onSurface = Color(0xFFE8EEF4),
    surfaceVariant = Color(0xFF202932),
    onSurfaceVariant = Color(0xFFB6C2CE),
    error = Color(0xFFEF5350),
)

@Composable
fun ItsL3Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ItsL3Colors, content = content)
}
