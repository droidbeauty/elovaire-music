package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode

// Light mode palette used across the whole app.
private val LightColors = lightColorScheme(
    primary = RoseAccent,
    inversePrimary = RoseAccent,
    tertiary = RoseAccent,
    onTertiary = Cloud,
    onPrimary = Cloud,
    secondary = Frost,
    onSecondary = InkText,
    background = Cloud,
    onBackground = InkText,
    surface = Snow,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Cloud,
    surfaceContainerLow = Snow,
    surfaceContainer = Snow,
    surfaceContainerHigh = Frost,
    surfaceContainerHighest = Frost,
    primaryContainer = RoseAccent.copy(alpha = 0.12f),
    onPrimaryContainer = InkText,
    secondaryContainer = Frost,
    onSecondaryContainer = InkText,
    outline = InkText.copy(alpha = 0.36f),
    outlineVariant = InkText.copy(alpha = 0.09f),
    onSurface = InkText,
    surfaceVariant = Frost,
    onSurfaceVariant = InkTextSecondary,
)

// Dark mode palette used across the whole app.
private val DarkColors = darkColorScheme(
    primary = RoseAccent,
    inversePrimary = RoseAccent,
    tertiary = RoseAccent,
    onTertiary = Cloud,
    onPrimary = Cloud,
    secondary = Graphite,
    onSecondary = Cloud,
    background = Night,
    onBackground = Cloud,
    surface = Carbon,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Night,
    surfaceContainerLow = Carbon,
    surfaceContainer = Carbon,
    surfaceContainerHigh = Graphite,
    surfaceContainerHighest = Graphite,
    primaryContainer = RoseAccent.copy(alpha = 0.12f),
    onPrimaryContainer = Cloud,
    secondaryContainer = Graphite,
    onSecondaryContainer = Cloud,
    outline = Cloud.copy(alpha = 0.36f),
    outlineVariant = Cloud.copy(alpha = 0.09f),
    onSurface = Cloud,
    surfaceVariant = Graphite,
    onSurfaceVariant = Slate,
)

internal val ColorScheme.artworkSurface: Color
    get() = if (surface == Snow) Color(0xFFEDEDED) else surface

internal val ColorScheme.equalizerAdjustment: Color
    get() = if (surface == Snow) Color(0xFF00764F) else Color(0xFF38CD93)

// Keep the saturated button fill, but lift blue text above 4.5:1 on Graphite.
internal val ColorScheme.primaryText: Color
    get() = if (surfaceVariant == Graphite) Color(0xFF72A8FF) else primary

@Composable
fun ElovaireTheme(
    themeMode: ThemeMode,
    textSizePreset: TextSizePreset = TextSizePreset.Default,
    content: @Composable () -> Unit,
) {
    // Resolves whether the app should render in dark mode for the current theme setting.
    val darkTheme = resolveDarkTheme(themeMode = themeMode, systemDark = isSystemInDarkTheme())

    // Picks the full Material color scheme for the resolved mode above.
    val colorScheme = elovaireResolvedColorScheme(darkTheme)

    CompositionLocalProvider(
        LocalTextScale provides textSizePreset.scaleFactor,
        LocalContentColor provides colorScheme.onBackground,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            // Android font scaling is applied by Compose.
            typography = remember(textSizePreset) { elovaireTypography(textSizePreset.scaleFactor) },
            // Shared shape system for cards, pills, and buttons.
            shapes = elovaireShapes(),
            content = content,
        )
    }
}

fun resolveDarkTheme(
    themeMode: ThemeMode,
    systemDark: Boolean,
): Boolean {
    // Controls how the System / Light / Dark picker maps to real theme output.
    return when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
}

fun themeBackgroundForMode(
    themeMode: ThemeMode,
    systemDark: Boolean,
): Color {
    // Convenience helper used when UI needs the resolved screen background color directly.
    return elovaireResolvedColorScheme(resolveDarkTheme(themeMode, systemDark)).background
}

fun elovaireResolvedColorScheme(darkTheme: Boolean): ColorScheme {
    // Single switch point between the light and dark palettes above.
    return if (darkTheme) DarkColors else LightColors
}
