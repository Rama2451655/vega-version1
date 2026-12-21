package com.vega.assistant.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AmoledVoid = Color(0xFF060914)
val GlassSurface = Color(0xFF0F1627)
val GlassSurfaceElevated = Color(0xFF182238)
val NeonCyan = Color(0xFF4DE8E0)
val NeonBlue = Color(0xFF5B8DFF)
val NeonViolet = Color(0xFF8B5CFF)
val NeonPurple = Color(0xFFD6A4FF)
val AuroraMint = Color(0xFF5CE1E6)
val WarmCoral = Color(0xFFFF8EC7)
val TextPrimary = Color(0xFFF6F9FF)
val TextSecondary = Color(0xFF9AA8C7)

val VegaDarkScheme: ColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = AmoledVoid,
    primaryContainer = Color(0xFF0F3545),
    onPrimaryContainer = NeonCyan,
    secondary = NeonPurple,
    onSecondary = AmoledVoid,
    secondaryContainer = Color(0xFF2D194A),
    onSecondaryContainer = NeonPurple,
    tertiary = NeonBlue,
    background = AmoledVoid,
    onBackground = TextPrimary,
    surface = GlassSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF334B75)
)

@Composable
fun VegaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VegaDarkScheme,
        content = content
    )
}
