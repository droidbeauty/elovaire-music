package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import elovaire.music.droidbeauty.app.R

// Primary font family used throughout the app.
private val GeistFamily = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)

private fun geist(size: Int, line: Int, tracking: Double, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = GeistFamily,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.sp,
    )

private val BaseTypography = Typography(
    displayLarge = geist(30, 36, -0.88, FontWeight.SemiBold),
    displayMedium = geist(26, 32, -0.72, FontWeight.SemiBold),
    displaySmall = geist(24, 30, -0.60, FontWeight.SemiBold),
    headlineLarge = geist(23, 29, -0.54, FontWeight.SemiBold),
    headlineMedium = geist(22, 28, -0.50, FontWeight.SemiBold),
    headlineSmall = geist(21, 27, -0.48, FontWeight.SemiBold),
    titleLarge = geist(20, 26, -0.46, FontWeight.SemiBold),
    titleMedium = geist(17, 23, -0.28, FontWeight.SemiBold),
    titleSmall = geist(15, 20, -0.18, FontWeight.Medium),
    bodyLarge = geist(15, 21, -0.12),
    bodyMedium = geist(14, 20, -0.08),
    bodySmall = geist(13, 18, 0.0),
    labelLarge = geist(13, 18, 0.04, FontWeight.Medium),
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
