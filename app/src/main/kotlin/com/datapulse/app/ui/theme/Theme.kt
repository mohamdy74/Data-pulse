package com.datapulse.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val WifiBlue = Color(0xFF2E9BFF)
val DataGreen = Color(0xFF2ECC71)

private val DarkColors = darkColorScheme(
    primary = WifiBlue,
    secondary = DataGreen,
    background = Color(0xFF0B0B10),
    surface = Color(0xFF17171F),
    onBackground = Color(0xFFF2F2F5),
    onSurface = Color(0xFFF2F2F5),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B6BCB),
    secondary = Color(0xFF12805C),
    background = Color(0xFFFAF9F6),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF211D18),
    onSurface = Color(0xFF211D18),
)

@Composable
fun DataPulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
