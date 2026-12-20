package com.datapulse.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Core brand tokens: AMOLED pure black, high-contrast neutrals, semantic accents.
val WifiBlue = Color(0xFF3B82F6)
val DataGreen = Color(0xFF22C55E)
val DownloadSky = Color(0xFF38BDF8)
val UploadViolet = Color(0xFFA78BFA)
val MobileTeal = Color(0xFF14B8A6)
val WarningAmber = Color(0xFFF59E0B)
val DangerRed = Color(0xFFEF4444)

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val DarkColors = darkColorScheme(
    primary = WifiBlue,
    onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFF000000),
    surface = Color(0xFF13131A),
    surfaceVariant = Color(0xFF1E1E28),
    surfaceContainer = Color(0xFF181822),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF9A9AA8),
    outline = Color(0xFF3A3A4A),
    outlineVariant = Color(0xFF262632),
    error = DangerRed,
)

private val LightColors = lightColorScheme(
    primary = WifiBlue,
    onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFFF8F7F4),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF0EEE9),
    surfaceContainer = Color(0xFFF5F3EE),
    onBackground = Color(0xFF1C1917),
    onSurface = Color(0xFF1C1917),
    onSurfaceVariant = Color(0xFF615B4E),
    outline = Color(0xFFCFC8B8),
    outlineVariant = Color(0xFFE3DED2),
    error = DangerRed,
)

private val DataPulseTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
    ),
)

private val Shapes16 = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun DataPulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val dyn = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (darkTheme) dyn.copy(background = Color(0xFF000000)) else dyn
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = DataPulseTypography,
        shapes = Shapes16,
        content = content,
    )
}
