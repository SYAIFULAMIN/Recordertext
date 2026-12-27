package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioCrimson,
    onPrimary = StudioTextPrimary,
    primaryContainer = StudioCrimsonContainer,
    onPrimaryContainer = StudioOnCrimsonContainer,
    secondary = StudioAmber,
    onSecondary = StudioObsidian,
    secondaryContainer = StudioAmberContainer,
    onSecondaryContainer = StudioOnAmberContainer,
    tertiary = StudioCyan,
    onTertiary = StudioObsidian,
    tertiaryContainer = StudioCyanContainer,
    onTertiaryContainer = StudioOnCyanContainer,
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioConsole,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioPanel,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioConsole,
    surfaceContainer = StudioPanel,
    surfaceContainerHigh = StudioPanelElevated,
    surfaceContainerHighest = StudioOutline,
    outline = StudioOutline,
    outlineVariant = StudioOutlineSubtle,
    error = StudioCrimson,
    onError = StudioTextPrimary
)

private val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NaraStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = Typography,
        shapes = StudioShapes,
        content = content
    )
}
