package com.cinetrail.tv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.cinetrail.tv.R

object Palette {
    val Bg = Color(0xFF050507)
    val BgSoft = Color(0xFF090A0F)
    val Surface = Color(0xFF0E1017)
    val SurfaceHigh = Color(0xFF151823)
    val SurfaceGlass = Color(0xE612141C)
    val Stroke = Color(0xFF292D3A)
    val StrokeSoft = Color(0xFF1B1E28)
    val TextPrimary = Color(0xFFF8F7F3)
    val TextSecondary = Color(0xFFB4B8C6)
    val TextTertiary = Color(0xFF7C8193)
    val Gold = Color(0xFFF5C451)
    val GoldLight = Color(0xFFFFE08A)
    val GoldDeep = Color(0xFFD99A27)
    val ImdbYellow = Color(0xFFF5C518)
    val Live = Color(0xFFFF4254)
    val Green = Color(0xFF4CD98A)
}

val BrandGoldGradient = Brush.linearGradient(
    colors = listOf(Color(0xFFFFE28F), Color(0xFFF5C451), Color(0xFFD99A27))
)

val BrandGoldHorizontal = Brush.horizontalGradient(
    colors = listOf(Color(0xFFFFE28F), Color(0xFFF5C451), Color(0xFFD99A27))
)

private fun onestWeight(weight: Int) = FontVariation.Settings(FontVariation.weight(weight))

val Onest = FontFamily(
    Font(R.font.onest_variable, FontWeight.Normal, variationSettings = onestWeight(400)),
    Font(R.font.onest_variable, FontWeight.Medium, variationSettings = onestWeight(500)),
    Font(R.font.onest_variable, FontWeight.SemiBold, variationSettings = onestWeight(600)),
    Font(R.font.onest_variable, FontWeight.Bold, variationSettings = onestWeight(700))
)

val Montserrat = FontFamily(
    Font(R.font.montserrat_bold, FontWeight.Bold)
)

private val colorScheme = darkColorScheme(
    primary = Palette.Gold,
    onPrimary = Color(0xFF1B1300),
    secondary = Palette.GoldLight,
    background = Palette.Bg,
    surface = Palette.Surface,
    surfaceVariant = Palette.SurfaceHigh,
    onBackground = Palette.TextPrimary,
    onSurface = Palette.TextPrimary,
    onSurfaceVariant = Palette.TextSecondary,
    outline = Palette.Stroke,
    error = Palette.Live
)

val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 58.sp, lineHeight = 62.sp, letterSpacing = (-0.8).sp),
    displayMedium = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-0.5).sp),
    displaySmall = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.3).sp),
    headlineLarge = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.8.sp)
)

@Composable
fun CineTrailTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
