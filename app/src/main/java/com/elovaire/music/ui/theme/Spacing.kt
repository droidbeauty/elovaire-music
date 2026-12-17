package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
object ElovaireSpacing {
    // Main top bar height on home/library/playlists/search.
    val topBarContentHeight: Dp = 56.dp

    // Top bar height on detail screens like album, playlist, artist, and changelog.
    val detailTopBarContentHeight: Dp = 56.dp

    // Default vertical gap between a top bar and the first content block on main screens.
    val topBarToFirstContentGap: Dp = 8.dp

    // Space above large hero artwork/headers on drill-in screens.
    val albumHeaderTopGap: Dp = 24.dp

    // Total reserved height for the compact now playing bar area.
    val miniPlayerReservedHeight: Dp = 86.dp

    // Visible height of the bottom navigation dock itself.
    val bottomNavigationBodyHeight: Dp = 56.dp

    // Shared extra scroll room below the last list item.
    val scrollTailPadding: Dp = 20.dp

    // Default top gap before the first list/grid block on detail screens.
    val detailListTopGap: Dp = 16.dp

    // Tighter top gap for compact control rows and chips under detail headers.
    val detailCompactTopGap: Dp = 12.dp

    // Larger top gap before full grouped sections/modules on detail screens.
    val detailSectionTopGap: Dp = 24.dp

    // Standard left/right screen padding used across most screens.
    val screenHorizontalPadding: Dp = 20.dp

    val actionPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    val moduleInset: Dp = 16.dp
    val itemGap: Dp = 12.dp
    val sectionHeaderGap: Dp = 8.dp
    val mediaRowInset: Dp = 10.dp
    val mediaRowArtwork: Dp = 44.dp

    // Standard gap between major stacked sections/modules.
    val sectionVerticalGap: Dp = 24.dp

    // Shared gap between a media title and its secondary text.
    val mediaTextStackGap: Dp = 4.dp

    // Top gap between now playing artwork and the title/artist row.
    val nowPlayingTitleTopGap: Dp = 8.dp

    // Bottom gap between the title/artist row and the progress bar in now playing.
    val nowPlayingTitleBottomGap: Dp = 0.dp
}
