package elovaire.music.droidbeauty.app.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat

internal fun useDarkSystemBarIcons(
    darkTheme: Boolean,
    showPlayerOverlay: Boolean,
    playerBackdropColor: Color,
): Boolean {
    return if (showPlayerOverlay) {
        Color.Black.contrastRatioAgainst(playerBackdropColor) >=
            Color.White.contrastRatioAgainst(playerBackdropColor)
    } else {
        !darkTheme
    }
}

@Composable
internal fun RootSystemBarEffect(
    darkTheme: Boolean,
    showPlayerOverlay: Boolean = false,
    playerBackdropColor: Color = Color.Unspecified,
) {
    val window = LocalActivity.current?.window ?: return
    val rootView = LocalView.current
    val usesDarkSystemBarIcons = useDarkSystemBarIcons(darkTheme, showPlayerOverlay, playerBackdropColor)
    // The window can reacquire system-bar control without the playback palette changing.
    SideEffect(window, rootView, LocalConfiguration.current, LocalWindowInfo.current.isWindowFocused, usesDarkSystemBarIcons) {
        val controller = WindowCompat.getInsetsController(window, rootView)
        controller.isAppearanceLightStatusBars = usesDarkSystemBarIcons
        controller.isAppearanceLightNavigationBars = usesDarkSystemBarIcons
    }
}
