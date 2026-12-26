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
    primary = TealElectric,
    onPrimary = Color(0xFF00201B),
    primaryContainer = TealDeep,
    onPrimaryContainer = TealGlow,
    secondary = CobaltVivid,
    onSecondary = Color(0xFF071536),
    secondaryContainer = CobaltContainer,
    onSecondaryContainer = Color(0xFFD5E1FF),
    tertiary = AmberStep,
    onTertiary = Color(0xFF2D1B00),
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = Color(0xFFFFDBA6),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF283652),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1D2840),
    error = CoralError,
    onError = Color(0xFF33040E),
    errorContainer = CoralContainer,
    onErrorContainer = Color(0xFFFFCDD5),
)

private val LightColorScheme = lightColorScheme(
    primary = TealLightPrimary,
    onPrimary = Color.White,
    primaryContainer = TealLightContainer,
    onPrimaryContainer = Color(0xFF002A23),
    secondary = CobaltLightSecondary,
    onSecondary = Color.White,
    secondaryContainer = CobaltLightContainer,
    onSecondaryContainer = Color(0xFF0B2366),
    tertiary = Color(0xFFAA6800),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE5B8),
    onTertiaryContainer = Color(0xFF331E00),
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBg,
    surfaceContainer = LightSurfaceHigh,
    surfaceContainerHigh = LightSurfaceHighest,
    surfaceContainerHighest = Color(0xFFD2DDEC),
    outline = LightBorder,
    outlineVariant = Color(0xFFDEE6F0),
    error = Color(0xFFBA1A3C),
    onError = Color.White,
    errorContainer = Color(0xFFFFD9DE),
    onErrorContainer = Color(0xFF410010),
)

private val ScreenPilotShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ScreenPilotTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ScreenPilotTypography,
        shapes = ScreenPilotShapes,
        content = content,
    )
}
