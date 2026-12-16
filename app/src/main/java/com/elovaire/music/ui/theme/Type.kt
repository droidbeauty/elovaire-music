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

// Base typography tokens before the user text-size multiplier is applied.
private val BaseTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.7).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 25.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 24.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        letterSpacing = 0.4.sp,
    ),
)

// App-wide multiplier used by the text-size slider in settings.
val LocalTextScale = staticCompositionLocalOf { 1f }

fun elovaireTypography(scaleFactor: Float): Typography {
    // Keep the five custom definitions and the other Material roles' existing metrics.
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
    // Helper for one-off font sizes that should still follow the text-size setting.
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
