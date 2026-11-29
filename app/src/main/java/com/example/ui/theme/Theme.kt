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
    primary = BroadcastCrimson,
    onPrimary = Color.White,
    primaryContainer = BroadcastCrimsonContainer,
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = TelemetryCyan,
    onSecondary = Color(0xFF042026),
    secondaryContainer = TelemetryCyanContainer,
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = StudioAmber,
    onTertiary = Color(0xFF281900),
    tertiaryContainer = StudioAmberContainer,
    onTertiaryContainer = Color(0xFFFEF3C7),
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = SlateSurface,
    onSurface = InkPrimary,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = InkSecondary,
    outline = SlateOutline,
    outlineVariant = Color(0xFF1F2737),
    error = Color(0xFFEF4444),
    onError = Color.White
)

private val StudioLightColorScheme = lightColorScheme(
    primary = Color(0xFFD91E43),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF4A1220),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = LightStudioBg,
    onBackground = LightInkPrimary,
    surface = LightStudioSurface,
    onSurface = LightInkPrimary,
    surfaceVariant = LightStudioVariant,
    onSurfaceVariant = LightInkSecondary,
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0)
)

val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun LivePulseTheme(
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
