package com.nexora.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nexora.ai.data.ThemeMode

val Violet = Color(0xFF7C5CFF)
val Cyan = Color(0xFF22D3EE)
val BrandGradient = Brush.linearGradient(listOf(Violet, Cyan))

private val Dark = darkColorScheme(
    primary = Color(0xFFA996FF),
    onPrimary = Color(0xFF1A0F4D),
    primaryContainer = Color(0xFF3A2D8C),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Cyan,
    onSecondary = Color(0xFF00363F),
    secondaryContainer = Color(0xFF0F3B45),
    onSecondaryContainer = Color(0xFFB8F3FF),
    tertiary = Color(0xFFFFB86B),
    background = Color(0xFF0B0F1A),
    onBackground = Color(0xFFE6E8F0),
    surface = Color(0xFF0B0F1A),
    onSurface = Color(0xFFE6E8F0),
    surfaceVariant = Color(0xFF1B2133),
    onSurfaceVariant = Color(0xFFB4BACB),
    surfaceContainerLowest = Color(0xFF070A12),
    surfaceContainerLow = Color(0xFF111624),
    surfaceContainer = Color(0xFF151B2B),
    surfaceContainerHigh = Color(0xFF1B2234),
    surfaceContainerHighest = Color(0xFF232B3F),
    outline = Color(0xFF3A4359),
    outlineVariant = Color(0xFF262E42),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF5C1D1D),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Light = lightColorScheme(
    primary = Color(0xFF5B3FE0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E0FF),
    onPrimaryContainer = Color(0xFF1C0C64),
    secondary = Color(0xFF00839A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDF5FD),
    onSecondaryContainer = Color(0xFF003640),
    tertiary = Color(0xFFB55F00),
    background = Color(0xFFFAFAFE),
    surface = Color(0xFFFAFAFE),
    surfaceVariant = Color(0xFFEDEEF6),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F4FA),
    surfaceContainer = Color(0xFFEFEFF7),
    surfaceContainerHigh = Color(0xFFE9E9F2),
    surfaceContainerHighest = Color(0xFFE3E3EE),
    outline = Color(0xFFC3C6D6),
    outlineVariant = Color(0xFFE0E2EC),
)

@Composable
fun NexoraTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
