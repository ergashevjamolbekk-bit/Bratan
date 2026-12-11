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

private val BratanDarkColorScheme = darkColorScheme(
    primary = StreetFlame,
    onPrimary = NightObsidian,
    primaryContainer = StreetFlameContainer,
    onPrimaryContainer = StreetAmberGlow,
    secondary = ElectricMint,
    onSecondary = NightObsidian,
    secondaryContainer = ElectricMintContainer,
    onSecondaryContainer = ElectricMint,
    tertiary = StreetAmberGlow,
    onTertiary = NightObsidian,
    background = NightObsidian,
    onBackground = CrispOffWhite,
    surface = NightSurface,
    onSurface = CrispOffWhite,
    surfaceVariant = NightSurfaceElevated,
    onSurfaceVariant = MutedSlate,
    surfaceContainerHigh = NightSurfaceHigh,
    outline = NightBorder,
    error = SoftErrorRed,
    onError = NightObsidian,
    errorContainer = SoftErrorContainer,
    onErrorContainer = SoftErrorRed,
)

private val BratanLightColorScheme = lightColorScheme(
    primary = StreetFlameDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE2D5),
    onPrimaryContainer = Color(0xFF4A1802),
    secondary = Color(0xFF0A8F5B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6F7E8),
    onSecondaryContainer = Color(0xFF033B24),
    tertiary = StreetAmberGlow,
    onTertiary = InkCharcoal,
    background = WarmPaper,
    onBackground = InkCharcoal,
    surface = WarmCard,
    onSurface = InkCharcoal,
    surfaceVariant = WarmCardElevated,
    onSurfaceVariant = InkMuted,
    surfaceContainerHigh = Color(0xFFEBE4D9),
    outline = LightBorder,
    error = Color(0xFFC62828),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E8),
    onErrorContainer = Color(0xFF69000D),
)

val BratanShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun BratanTheme(
    darkTheme: Boolean = true,
    useSystemTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val resolvedDark = if (useSystemTheme) isSystemInDarkTheme() else darkTheme
    val colorScheme = if (resolvedDark) BratanDarkColorScheme else BratanLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = BratanShapes,
        content = content,
    )
}
