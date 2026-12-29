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

/** Merah, kuning, dan biru digelapkan supaya tulisan berwarna tetap terbaca di atas putih (kontras di atas 4,5). */
private val StudioLightColorScheme = lightColorScheme(
    primary = Color(0xFFCF1743),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0E6),
    onPrimaryContainer = Color(0xFF7A0B25),
    secondary = Color(0xFF945700),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE7BF),
    onSecondaryContainer = Color(0xFF4A2C00),
    tertiary = Color(0xFF0369A1),
    onTertiary = Color.White,
    tertiaryContainer = StudioOnCyanContainer,
    onTertiaryContainer = Color(0xFF0B3A57),
    background = Color(0xFFF5F6F9),
    onBackground = Color(0xFF10151D),
    surface = Color.White,
    onSurface = Color(0xFF10151D),
    surfaceVariant = Color(0xFFEBEEF3),
    onSurfaceVariant = Color(0xFF4A5568),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF0F2F6),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFDDE2EA),
    outline = Color(0xFF8A96A8),
    outlineVariant = Color(0xFFDDE2EA),
    error = Color(0xFFCF1743),
    onError = Color.White
)

private val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NaraStudioTheme(
    isLight: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (isLight) StudioLightColorScheme else StudioDarkColorScheme,
        typography = Typography,
        shapes = StudioShapes,
        content = content
    )
}
