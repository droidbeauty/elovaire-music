package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import elovaire.music.droidbeauty.app.R

// Primary font family used throughout the app.
private val GeistFamily = FontFamily(
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)

// Bound the number of resolved typefaces while interpolating the lyrics weight axis.
internal const val LyricWeightStep = 5
internal val LyricFontFamily = FontFamily(
    (FontWeight.Medium.weight..FontWeight.SemiBold.weight step LyricWeightStep).map { weight ->
        Font(
            resId = R.font.geist_variable,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )
    },
)

private fun geist(
    size: Int,
    line: Int,
    tracking: Double,
    weight: FontWeight = FontWeight.Medium,
    proportionalDigits: Boolean = false,
) = TextStyle(
    fontFamily = GeistFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
    lineBreak = if (size >= 18) LineBreak.Heading else LineBreak.Simple,
    fontFeatureSettings = if (proportionalDigits) "pnum" else "tnum",
)

private val BaseTypography = Typography(
    displayLarge = geist(36, 42, -1.16, FontWeight.SemiBold),
    displayMedium = geist(30, 36, -0.90, FontWeight.SemiBold),
    displaySmall = geist(28, 34, -0.78, FontWeight.SemiBold),
    headlineLarge = geist(26, 32, -0.65, FontWeight.SemiBold),
    headlineMedium = geist(24, 30, -0.60, FontWeight.SemiBold),
    headlineSmall = geist(22, 28, -0.48, FontWeight.SemiBold),
    titleLarge = geist(20, 26, -0.46, FontWeight.SemiBold),
    titleMedium = geist(18, 24, -0.22, FontWeight.SemiBold),
    titleSmall = geist(16, 22, -0.14, FontWeight.Medium),
    bodyLarge = geist(16, 23, -0.10, proportionalDigits = true),
    bodyMedium = geist(14, 20, -0.08, proportionalDigits = true),
    bodySmall = geist(13, 18, 0.0, proportionalDigits = true),
    labelLarge = geist(14, 20, 0.0, FontWeight.Medium),
    labelMedium = geist(12, 16, 0.08, FontWeight.Medium),
    labelSmall = geist(11, 15, 0.16, FontWeight.Medium),
)

val LocalTextScale = staticCompositionLocalOf { 1f }

fun elovaireTypography(scaleFactor: Float): Typography {
    if (scaleFactor == 1f) return BaseTypography
    return BaseTypography.copy(
        displayLarge = BaseTypography.displayLarge.scaled(scaleFactor),
        displayMedium = BaseTypography.displayMedium.scaled(scaleFactor),
        displaySmall = BaseTypography.displaySmall.scaled(scaleFactor),
        headlineLarge = BaseTypography.headlineLarge.scaled(scaleFactor),
        headlineMedium = BaseTypography.headlineMedium.scaled(scaleFactor),
        headlineSmall = BaseTypography.headlineSmall.scaled(scaleFactor),
        titleLarge = BaseTypography.titleLarge.scaled(scaleFactor),
        titleMedium = BaseTypography.titleMedium.scaled(scaleFactor),
        titleSmall = BaseTypography.titleSmall.scaled(scaleFactor),
        bodyLarge = BaseTypography.bodyLarge.scaled(scaleFactor),
        bodyMedium = BaseTypography.bodyMedium.scaled(scaleFactor),
        bodySmall = BaseTypography.bodySmall.scaled(scaleFactor),
        labelLarge = BaseTypography.labelLarge.scaled(scaleFactor),
        labelMedium = BaseTypography.labelMedium.scaled(scaleFactor),
        labelSmall = BaseTypography.labelSmall.scaled(scaleFactor),
    )
}

@Composable
fun elovaireScaledSp(baseSize: Float): TextUnit {
    // Helper for one-off font sizes.
    return (baseSize * LocalTextScale.current).sp
}

private fun TextStyle.scaled(scaleFactor: Float): TextStyle {
    // Keeps font size, line height, and letter spacing moving together when text size changes.
    return copy(
        fontFamily = GeistFamily,
        fontSize = fontSize.scaled(scaleFactor),
        lineHeight = lineHeight.scaled(scaleFactor),
        letterSpacing = letterSpacing.scaled(scaleFactor),
    )
}

private fun TextUnit.scaled(scaleFactor: Float): TextUnit {
    return if (isSp) this * scaleFactor else this
}
