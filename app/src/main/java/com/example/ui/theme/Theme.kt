package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val WavecraftDarkColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = OnAmber,
    primaryContainer = StudioAmberDeep,
    onPrimaryContainer = StudioAmberBright,
    secondary = StudioCyan,
    onSecondary = OnCyan,
    secondaryContainer = StudioCyanDeep,
    onSecondaryContainer = StudioCyan,
    tertiary = StudioEmerald,
    onTertiary = OnCyan,
    tertiaryContainer = StudioEmeraldDeep,
    onTertiaryContainer = StudioEmerald,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceElevated,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerHighest = Color(0xFF28344A),
    outline = StudioOutline,
    outlineVariant = StudioOutlineSubtle,
    error = StudioRose,
    onError = Color(0xFF2B020C),
    errorContainer = StudioRoseDeep,
    onErrorContainer = StudioRose
)

private val WavecraftShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WavecraftTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WavecraftDarkColorScheme,
        typography = AppTypography,
        shapes = WavecraftShapes,
        content = content
    )
}
