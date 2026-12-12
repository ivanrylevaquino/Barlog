package com.barlog.android.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object BarLogColors {
    val Bg = Color(0xFFF2F5F3)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF22302D)
    val Muted = Color(0xFF6B7B77)
    val Line = Color(0xFFDDE5E1)
    val Accent = Color(0xFF5B8A78)
    val AccentInk = Color(0xFF3F6B59)
    val AccentSoft = Color(0xFFE3EEE9)
    val Sky = Color(0xFF8FA9BD)
    val Warn = Color(0xFF9A7230)
    val WarnSoft = Color(0xFFF7EFDC)
    val WarnBar = Color(0xFFC9A05A)
    val Bad = Color(0xFFA05555)
    val BadSoft = Color(0xFFF6E4E4)
    val BadBar = Color(0xFFBD7676)
    val SegTrack = Color(0xFFE6ECE9)
    val NeutralPill = Color(0xFFE8EDEA)
}

private val LightColors = lightColorScheme(
    primary = BarLogColors.Accent,
    onPrimary = Color.White,
    primaryContainer = BarLogColors.AccentSoft,
    onPrimaryContainer = BarLogColors.AccentInk,
    secondary = BarLogColors.Sky,
    onSecondary = BarLogColors.Ink,
    background = BarLogColors.Bg,
    onBackground = BarLogColors.Ink,
    surface = BarLogColors.Surface,
    onSurface = BarLogColors.Ink,
    surfaceVariant = BarLogColors.SegTrack,
    onSurfaceVariant = BarLogColors.Muted,
    outline = BarLogColors.Line,
    error = BarLogColors.Bad,
    onError = Color.White,
    errorContainer = BarLogColors.BadSoft,
    onErrorContainer = BarLogColors.Bad
)

val BarLogShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

val BarLogTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.02).sp,
        color = BarLogColors.Ink
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = BarLogColors.Ink
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = BarLogColors.Ink
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = BarLogColors.Ink
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = BarLogColors.Ink
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = BarLogColors.Muted
    )
)

@Composable
fun BarLogTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        shapes = BarLogShapes,
        typography = BarLogTypography,
        content = content
    )
}
