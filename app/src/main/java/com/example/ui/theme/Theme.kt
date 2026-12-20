package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val UltraEnhanceDarkColorScheme = darkColorScheme(
    primary = CapCutAqua,
    onPrimary = CapCutDarkInk,
    primaryContainer = CapCutTealDeep,
    onPrimaryContainer = TextPrimary,
    secondary = CapCutCyanMid,
    onSecondary = CapCutDarkInk,
    secondaryContainer = CobaltBlue,
    onSecondaryContainer = TextPrimary,
    tertiary = CapCutMint,
    onTertiary = CapCutDarkInk,
    background = CapCutBlack,
    onBackground = TextPrimary,
    surface = CapCutPanel,
    onSurface = TextPrimary,
    surfaceVariant = CapCutCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = CapCutBlack,
    surfaceContainerLow = CapCutPanel,
    surfaceContainer = CapCutCard,
    surfaceContainerHigh = CapCutElevated,
    outline = CapCutHairline,
    outlineVariant = CapCutCyanMid,
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainer,
    onErrorContainer = Color(0xFFFFD9DF)
)

private val UltraEnhanceLightColorScheme = lightColorScheme(
    primary = LightStudioColors.accentCyan,
    onPrimary = Color.White,
    primaryContainer = LightStudioColors.cobalt,
    onPrimaryContainer = LightStudioColors.textPrimary,
    secondary = LightStudioColors.accentCyanMid,
    onSecondary = Color.White,
    secondaryContainer = LightStudioColors.indigoAccent,
    onSecondaryContainer = LightStudioColors.textPrimary,
    tertiary = LightStudioColors.accentMint,
    onTertiary = Color.White,
    background = LightStudioColors.void,
    onBackground = LightStudioColors.textPrimary,
    surface = LightStudioColors.panel,
    onSurface = LightStudioColors.textPrimary,
    surfaceVariant = LightStudioColors.card,
    onSurfaceVariant = LightStudioColors.textSecondary,
    surfaceContainerLowest = LightStudioColors.void,
    surfaceContainerLow = LightStudioColors.panel,
    surfaceContainer = LightStudioColors.card,
    surfaceContainerHigh = LightStudioColors.elevated,
    outline = LightStudioColors.border,
    outlineVariant = LightStudioColors.accentCyanMid,
    error = LightStudioColors.error,
    onError = Color.White,
    errorContainer = LightStudioColors.errorContainer,
    onErrorContainer = Color(0xFF7A1026)
)

val LocalStudioColors = staticCompositionLocalOf { DarkStudioColors }
val LocalIsDarkTheme = staticCompositionLocalOf { true }

object StudioTheme {
    val colors: StudioColors
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalIsDarkTheme.current
}

private val UltraEnhanceShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun UltraEnhanceTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val studioColors = if (darkTheme) DarkStudioColors else LightStudioColors
    val materialScheme = if (darkTheme) UltraEnhanceDarkColorScheme else UltraEnhanceLightColorScheme

    CompositionLocalProvider(
        LocalStudioColors provides studioColors,
        LocalIsDarkTheme provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = AppTypography,
            shapes = UltraEnhanceShapes,
            content = content
        )
    }
}
