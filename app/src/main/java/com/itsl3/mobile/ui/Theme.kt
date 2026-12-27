package com.itsl3.mobile.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 与电脑版 itsl3 qml/Main.qml 的 theme 完全一致色板（深色模式）
 */
object ItsL3 {
    val accent = Color(0xFF2F6BED)
    val accentText = Color(0xFF6395FA)
    val accentSoft = Color(0x2E2F6BED)
    val background = Color(0xFF0F1115)
    val sidebar = Color(0xFF14171C)
    val surface = Color(0xFF171A20)
    val surfaceAlt = Color(0xFF1E222A)
    val hover = Color(0xFF262B36)
    val field = Color(0xFF1E222A)
    val text = Color(0xFFEEF1F6)
    val secondaryText = Color(0xFFA5ADBB)
    val mutedText = Color(0xFF78808F)
    val border = Color(0xFF272C36)
    val danger = Color(0xFFDC3D43)
    val success = Color(0xFF16A34A)
    val warning = Color(0xFFD97706)
}

private val DesktopDarkColors = darkColorScheme(
    primary = ItsL3.accent,
    onPrimary = Color.White,
    primaryContainer = ItsL3.accentSoft,
    onPrimaryContainer = ItsL3.accentText,
    secondary = ItsL3.accentText,
    onSecondary = Color.White,
    secondaryContainer = ItsL3.surfaceAlt,
    onSecondaryContainer = ItsL3.text,
    tertiary = ItsL3.accentText,
    background = ItsL3.background,
    onBackground = ItsL3.text,
    surface = ItsL3.surface,
    onSurface = ItsL3.text,
    surfaceVariant = ItsL3.surfaceAlt,
    onSurfaceVariant = ItsL3.secondaryText,
    surfaceTint = ItsL3.accent,
    surfaceContainerLowest = ItsL3.background,
    surfaceContainerLow = ItsL3.sidebar,
    surfaceContainer = ItsL3.surface,
    surfaceContainerHigh = ItsL3.surfaceAlt,
    surfaceContainerHighest = ItsL3.hover,
    outline = ItsL3.border,
    outlineVariant = ItsL3.border,
    error = ItsL3.danger,
    onError = Color.White,
    errorContainer = Color(0xFF3A1E22),
    onErrorContainer = Color(0xFFFFB4B6),
)

private val DesktopShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Composable
fun ItsL3Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DesktopDarkColors, shapes = DesktopShapes, content = content)
}
