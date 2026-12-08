package com.skyabove.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

object SkyColors {
    val DeepSpace = Color(0xFF040811)
    val MidnightNavy = Color(0xFF0A1324)
    val GlassPanel = Color(0xCC0A1526)
    val GlassPanelFocused = Color(0xE612243F)
    val GlassBorder = Color(0x4438BDF8)
    val GlassBorderStrong = Color(0xAA38BDF8)

    val CyanAccent = Color(0xFF38BDF8)
    val CyanGlow = Color(0xFF7DD3FC)
    val AmberAccent = Color(0xFFF59E0B)
    val AmberGlow = Color(0xFFFCD34D)
    val EmeraldLive = Color(0xFF34D399)
    val CoralMilitary = Color(0xFFF87171)
    val VioletHighAlt = Color(0xFFA78BFA)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val SkyDarkColorScheme = darkColorScheme(
    primary = SkyColors.CyanAccent,
    onPrimary = SkyColors.DeepSpace,
    secondary = SkyColors.AmberAccent,
    onSecondary = SkyColors.DeepSpace,
    background = SkyColors.DeepSpace,
    onBackground = SkyColors.TextPrimary,
    surface = SkyColors.MidnightNavy,
    onSurface = SkyColors.TextPrimary,
    surfaceVariant = Color(0xFF132238),
    onSurfaceVariant = SkyColors.TextSecondary,
    border = SkyColors.GlassBorder
)

private val SkyTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 36.sp,
        letterSpacing = 1.5.sp,
        color = SkyColors.TextPrimary
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        letterSpacing = 0.8.sp,
        color = SkyColors.TextPrimary
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = 0.6.sp,
        color = SkyColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        letterSpacing = 0.5.sp,
        color = SkyColors.TextPrimary
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        color = SkyColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        color = SkyColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        letterSpacing = 0.8.sp,
        color = SkyColors.TextPrimary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp,
        color = SkyColors.TextSecondary
    )
)

@Composable
fun SkyAboveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkyDarkColorScheme,
        typography = SkyTypography,
        content = content
    )
}
