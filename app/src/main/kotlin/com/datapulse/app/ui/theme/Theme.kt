package com.datapulse.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Exact preview palette (wifi_render.py)
val WifiBlue = Color(0xFF3B82F6)
val DataGreen = Color(0xFF22C55E)

private val DarkColors = darkColorScheme(
    primary = WifiBlue, onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFF0B0B10),
    surface = Color(0xFF17171F),
    surfaceVariant = Color(0xFF20202A),
    onBackground = Color(0xFFF2F2F5),
    onSurface = Color(0xFFF2F2F5),
    onSurfaceVariant = Color(0xFF9A9AA5),
    outline = WifiBlue,
    outlineVariant = Color(0xFF2A2A36),
)
private val LightColors = lightColorScheme(
    primary = WifiBlue, onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFFFAF9F6),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF3F1EC),
    onBackground = Color(0xFF211D18),
    onSurface = Color(0xFF211D18),
    onSurfaceVariant = Color(0xFF615B4E),
    outline = WifiBlue,
    outlineVariant = Color(0xFFE3DED2),
)
@Composable
fun DataPulseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
