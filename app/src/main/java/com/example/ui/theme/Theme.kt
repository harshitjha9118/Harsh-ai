package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val HarshDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnElectricCyan,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = RoyalAmber,
    onSecondary = OnRoyalAmber,
    secondaryContainer = RoyalAmberContainer,
    onSecondaryContainer = RoyalAmberSoft,
    tertiary = NeuralEmerald,
    onTertiary = Color(0xFF00210E),
    tertiaryContainer = NeuralEmeraldContainer,
    onTertiaryContainer = NeuralEmerald,
    background = ObsidianVoid,
    onBackground = StarlightWhite,
    surface = ObsidianSurface,
    onSurface = StarlightWhite,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MistSlate,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF253556),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = CrimsonAlert,
    onError = Color.White,
    errorContainer = CrimsonAlertContainer,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val HarshLightColorScheme = lightColorScheme(
    primary = DeepCyanLight,
    onPrimary = Color.White,
    primaryContainer = DeepCyanContainerLight,
    onPrimaryContainer = Color(0xFF001F27),
    secondary = DeepAmberLight,
    onSecondary = Color.White,
    secondaryContainer = DeepAmberContainerLight,
    onSecondaryContainer = Color(0xFF2D1900),
    tertiary = Color(0xFF006D3B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFA7F5C2),
    onTertiaryContainer = Color(0xFF00210E),
    background = PorcelainBackground,
    onBackground = InkDark,
    surface = PorcelainSurface,
    onSurface = InkDark,
    surfaceVariant = PorcelainSurfaceHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = PorcelainSurface,
    surfaceContainerLow = PorcelainBackground,
    surfaceContainer = PorcelainSurfaceHigh,
    surfaceContainerHigh = PorcelainSurfaceHighest,
    surfaceContainerHighest = Color(0xFFD0DCF0),
    outline = LightOutline,
    outlineVariant = Color(0xFFE0E8F5),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

val HarshShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun HarshAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HarshDarkColorScheme else HarshLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = HarshShapes,
        content = content
    )
}
