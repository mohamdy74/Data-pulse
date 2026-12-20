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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 60-30-10 OLED Palette:
// 60% pure black (#000000), 30% tonal surfaces (#121218 / #1B1B24), 10% single brand accent (#4F8CFF).
val BrandPrimary = Color(0xFF4F8CFF)
val WifiBlue = BrandPrimary
val DownloadSky = BrandPrimary
val UploadViolet = Color(0xFF7C8EA6) // Muted cool slate-blue (no competing rainbow hue)
val MobileTeal = Color(0xFF7C8EA6)

// Semantic status colors (strictly reserved for health/alerts/dots).
val DataGreen = Color(0xFF22C55E)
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
fun TextStyle.ltrNum(): TextStyle = copy(fontFeatureSettings = "tnum", textDirection = TextDirection.Ltr)

private val DarkColors = darkColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFF000000),
    surface = Color(0xFF121218),
    surfaceVariant = Color(0xFF1B1B24),
    surfaceContainer = Color(0xFF16161E),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF8E92A4),
    outline = Color(0xFF333646),
    outlineVariant = Color(0xFF222430),
    error = DangerRed,
)

private val LightColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    secondary = DataGreen,
    background = Color(0xFFF7F6F3),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFEDE8),
    surfaceContainer = Color(0xFFF3F1EC),
    onBackground = Color(0xFF1A1917),
    onSurface = Color(0xFF1A1917),
    onSurfaceVariant = Color(0xFF636058),
    outline = Color(0xFFCFCBC1),
    outlineVariant = Color(0xFFE3E0D8),
    error = DangerRed,
)

private val DataPulseTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum",
        textDirection = TextDirection.Ltr,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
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
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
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
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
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
