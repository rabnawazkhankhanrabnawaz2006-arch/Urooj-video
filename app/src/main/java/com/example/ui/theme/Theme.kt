package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = ElectricViolet,
    onPrimary = Color.White,
    primaryContainer = DeepVioletContainer,
    onPrimaryContainer = StudioTextPrimary,
    secondary = NeonMagenta,
    onSecondary = Color.White,
    secondaryContainer = DeepMagentaContainer,
    onSecondaryContainer = Color(0xFFFFD8EC),
    tertiary = CyanPulse,
    onTertiary = Color(0xFF002026),
    tertiaryContainer = DeepCyanContainer,
    onTertiaryContainer = Color(0xFFBDF5FF),
    background = ObsidianVoid,
    onBackground = StudioTextPrimary,
    surface = DeepPurpleBase,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurface,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainer = StudioSurface,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerLowest = ObsidianVoid,
    outline = StudioOutline,
    outlineVariant = StudioOutlineSubtle,
    error = CrimsonError,
    onError = Color.White
)

private val StudioLightColorScheme = lightColorScheme(
    primary = LightPrimaryViolet,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF21005D),
    secondary = LightSecondaryMagenta,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E7),
    onSecondaryContainer = Color(0xFF3E001E),
    tertiary = LightCyanAccent,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCFF7FF),
    onTertiaryContainer = Color(0xFF001F27),
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerLowest = LightCanvas,
    outline = LightOutline,
    outlineVariant = Color(0xFFE6DFF7),
    error = CrimsonError,
    onError = Color.White
)

val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AiVideoStudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}
