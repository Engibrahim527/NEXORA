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

/** Warm, quiet palette: ivory paper in light mode, warm charcoal in dark mode, copper accent. */
val Copper = Color(0xFFC4673F)
val Spark = Brush.linearGradient(listOf(Color(0xFFD9774F), Color(0xFFB8552F)))
val BrandGradient = Spark

private val Dark = darkColorScheme(
    primary = Color(0xFFE08A62),
    onPrimary = Color(0xFF3A1606),
    primaryContainer = Color(0xFF5A2E1A),
    onPrimaryContainer = Color(0xFFFFDCCB),
    secondary = Color(0xFFD6C7A8),
    onSecondary = Color(0xFF2E2717),
    secondaryContainer = Color(0xFF3E3828),
    onSecondaryContainer = Color(0xFFF1E3C4),
    tertiary = Color(0xFFE0B26A),
    background = Color(0xFF262522),
    onBackground = Color(0xFFEDEAE2),
    surface = Color(0xFF262522),
    onSurface = Color(0xFFEDEAE2),
    surfaceVariant = Color(0xFF34322E),
    onSurfaceVariant = Color(0xFFB9B4A8),
    surfaceContainerLowest = Color(0xFF1C1B19),
    surfaceContainerLow = Color(0xFF2A2926),
    surfaceContainer = Color(0xFF302E2B),
    surfaceContainerHigh = Color(0xFF363431),
    surfaceContainerHighest = Color(0xFF3F3D39),
    outline = Color(0xFF5A564E),
    outlineVariant = Color(0xFF3F3C37),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF5C1D1D),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Light = lightColorScheme(
    primary = Color(0xFFB85A33),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF7DFD2),
    onPrimaryContainer = Color(0xFF3D1505),
    secondary = Color(0xFF6E6250),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE5D6),
    onSecondaryContainer = Color(0xFF2B2418),
    tertiary = Color(0xFF9A6A12),
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF2B2A27),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF2B2A27),
    surfaceVariant = Color(0xFFEFEBE2),
    onSurfaceVariant = Color(0xFF6B675E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F2EB),
    surfaceContainer = Color(0xFFF1EDE4),
    surfaceContainerHigh = Color(0xFFEDE9DF),
    surfaceContainerHighest = Color(0xFFE6E1D6),
    outline = Color(0xFFCFC9BC),
    outlineVariant = Color(0xFFE4DFD4),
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
