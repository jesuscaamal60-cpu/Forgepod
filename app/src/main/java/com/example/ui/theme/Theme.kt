package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = SignalOrange,
    onPrimary = Color.White,
    primaryContainer = SignalOrangeContainerDark,
    onPrimaryContainer = OnSignalOrangeContainerDark,
    secondary = Color(0xFF7B88A8),
    onSecondary = Color.White,
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = SilverInk,
    tertiary = VerifiedEmerald,
    onTertiary = Color(0xFF052915),
    background = ObsidianBg,
    onBackground = SilverInk,
    surface = ObsidianSurface,
    onSurface = SilverInk,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedSlateInk,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF252A36),
    error = ErrorCoral,
    onError = Color.White,
    errorContainer = ErrorCoralDarkBg
)

private val LightColorScheme = lightColorScheme(
    primary = SignalOrangeDark,
    onPrimary = Color.White,
    primaryContainer = SignalOrangeContainerLight,
    onPrimaryContainer = OnSignalOrangeContainerLight,
    secondary = Color(0xFF4C566E),
    onSecondary = Color.White,
    secondaryContainer = AluminumSurfaceHigh,
    onSecondaryContainer = SlateInk,
    tertiary = VerifiedEmeraldLightInk,
    onTertiary = Color.White,
    background = AluminumBg,
    onBackground = SlateInk,
    surface = AluminumSurface,
    onSurface = SlateInk,
    surfaceVariant = AluminumSurfaceHigh,
    onSurfaceVariant = SlateMutedInk,
    surfaceContainerLowest = AluminumSurface,
    surfaceContainerLow = AluminumBg,
    surfaceContainer = AluminumSurfaceHigh,
    surfaceContainerHigh = AluminumSurfaceHighest,
    outline = AluminumBorder,
    outlineVariant = Color(0xFFE1E5EE),
    error = ErrorCoral,
    onError = Color.White,
    errorContainer = ErrorCoralLightBg
)

val PodForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun PodForgeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PodForgeTypography,
        shapes = PodForgeShapes,
        content = content
    )
}
