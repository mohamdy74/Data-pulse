package com.datapulse.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

// Audit tokens adapted to user choices: Downforce OLED dark, wifi blue,
// mobile-data green, light glass touch on menus/floating bar only.
val WifiBlue = Color(0xFF3B82F6)
val DataGreen = Color(0xFF22C55E)
val DownloadSky = Color(0xFF38BDF8)
val UploadViolet = Color(0xFFA78BFA)
val MobileTeal = Color(0xFF14B8A6)
val WarningAmber = Color(0xFFF59E0B)
val DangerRed = Color(0xFFEF4444)
object Space { val xs=4.dp; val sm=8.dp; val md=12.dp; val lg=16.dp; val xl=24.dp; val clearance=96.dp }
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val DarkColors = darkColorScheme(
    primary = WifiBlue, onPrimary = Color.White, secondary = DataGreen,
    background = Color(0xFF000000), surface = Color(0xFF17171F),
    surfaceVariant = Color(0xFF20202A), surfaceContainer = Color(0xFF1C1C26),
    onBackground = Color(0xFFF1F5F9), onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF9A9AA5), outline = Color(0xFF3A3A48),
    outlineVariant = Color(0xFF2A2A36), error = DangerRed)
private val LightColors = lightColorScheme(
    primary = WifiBlue, onPrimary = Color.White, secondary = DataGreen,
    background = Color(0xFFFAF9F6), surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF3F1EC), surfaceContainer = Color(0xFFF7F4EE),
    onBackground = Color(0xFF211D18), onSurface = Color(0xFF211D18),
    onSurfaceVariant = Color(0xFF615B4E), outline = Color(0xFFCFC8B8),
    outlineVariant = Color(0xFFE3DED2), error = DangerRed)
private val Shapes16 = Shapes(small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp))
@Composable
fun DataPulseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = Shapes16, content = content)
}
