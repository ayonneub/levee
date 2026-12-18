package com.example.levee.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = RiverBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E9F8),
    onPrimaryContainer = RiverNavy,
    secondary = LeveeTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDF1EC),
    background = SurfaceLight,
    surface = Color.White,
    surfaceVariant = Color(0xFFE8EEF5),
    onSurface = Color(0xFF14202E),
    onSurfaceVariant = Color(0xFF5A6878),
    outline = Color(0xFFC5D0DC)
)

private val DarkColors = darkColorScheme(
    primary = RiverBlueLight,
    onPrimary = RiverNavy,
    primaryContainer = Color(0xFF123B5A),
    onPrimaryContainer = Color(0xFFD3E9F8),
    secondary = LeveeTealLight,
    onSecondary = Color(0xFF00332E),
    secondaryContainer = Color(0xFF0F4A44),
    background = SurfaceDark,
    surface = CardDark,
    surfaceVariant = Color(0xFF223042),
    onSurface = Color(0xFFE3EAF2),
    onSurfaceVariant = Color(0xFFA3B1C2),
    outline = Color(0xFF3A4A5E)
)

@Composable
fun LeveeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Fixed brand colours (no wallpaper-based dynamic colour) for a consistent look.
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content
    )
}
