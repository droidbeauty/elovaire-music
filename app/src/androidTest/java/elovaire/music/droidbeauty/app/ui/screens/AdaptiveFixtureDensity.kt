package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.unit.Density
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity

// Fit the simulated window inside the host without changing its logical size or font scale.
internal fun PlaylistTestActivity.adaptiveFixtureDensity(
    widthDp: Int = 840,
    fontScale: Float = resources.configuration.fontScale,
): Density {
    val display = resources.displayMetrics
    return Density(minOf(1f, display.widthPixels.toFloat() / widthDp, display.heightPixels / 800f), fontScale)
}
