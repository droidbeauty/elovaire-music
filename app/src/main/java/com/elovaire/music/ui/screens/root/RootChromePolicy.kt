package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.ui.theme.ElovaireSpacing

internal data class RootChromeVisibility(
    val showTopLevelChrome: Boolean,
    val showBottomNavigation: Boolean,
    val hideCompactNowPlaying: Boolean,
    val reserveCompactNowPlayingSpace: Boolean,
    val canHostCompactNowPlaying: Boolean,
    private val playerLayerState: () -> PlayerLayerState,
    private val artistInfoOverlayVisible: Boolean,
    val showSharedTopBarBackdrop: Boolean,
) {
    val showPlayerOverlay: Boolean
        get() = canHostCompactNowPlaying && playerLayerState() == PlayerLayerState.Expanded
    val showGlobalNowPlaying: Boolean
        get() = canHostCompactNowPlaying && !hideCompactNowPlaying &&
            !artistInfoOverlayVisible && playerLayerState() != PlayerLayerState.Expanded
    val reenteringFromPlayer: Boolean
        get() = playerLayerState() == PlayerLayerState.ReturningToCompact
}

internal fun rootChromeVisibility(
    currentRoute: String?,
    keyboardVisible: Boolean,
    searchQueryActive: Boolean,
    currentSongPresent: Boolean,
    playerLayerState: PlayerLayerState,
    artistInfoOverlayVisible: Boolean = false,
): RootChromeVisibility = rootChromeVisibility(
    currentRoute, keyboardVisible, searchQueryActive, currentSongPresent, { playerLayerState }, artistInfoOverlayVisible,
)

internal fun rootChromeVisibility(
    currentRoute: String?,
    keyboardVisible: Boolean,
    searchQueryActive: Boolean,
    currentSongPresent: Boolean,
    playerLayerState: () -> PlayerLayerState,
    artistInfoOverlayVisible: Boolean = false,
): RootChromeVisibility {
    val hideCompactNowPlaying = (keyboardVisible && currentRoute == PLAYLISTS_ROUTE) ||
        (currentRoute == SEARCH_ROUTE && searchQueryActive) ||
        currentRoute in CompactNowPlayingHiddenRoutes
    val canHostCompactNowPlaying = currentSongPresent
    return RootChromeVisibility(
        showTopLevelChrome = currentRoute in TopLevelRoutes,
        showBottomNavigation = currentRoute in BottomNavigationRoutes,
        hideCompactNowPlaying = hideCompactNowPlaying,
        reserveCompactNowPlayingSpace = currentSongPresent && !hideCompactNowPlaying,
        canHostCompactNowPlaying = canHostCompactNowPlaying,
        playerLayerState = playerLayerState,
        artistInfoOverlayVisible = artistInfoOverlayVisible,
        showSharedTopBarBackdrop = currentRoute != null && currentRoute != PLAYER_ROUTE,
    )
}

internal fun rootScaffoldPadding(
    showTopLevelChrome: Boolean,
    showBottomNavigation: Boolean,
    reserveCompactNowPlayingSpace: Boolean,
    topBarHeight: Dp,
    innerTopPadding: Dp,
    bottomNavHeight: Dp,
): RootRoutePadding {
    val bottomContentPadding =
        (if (showBottomNavigation) bottomNavHeight else 0.dp) +
            (if (reserveCompactNowPlayingSpace) ElovaireSpacing.miniPlayerReservedHeight else 0.dp) +
            ElovaireSpacing.scrollTailPadding
    return RootRoutePadding(
        topContent = if (showTopLevelChrome) {
            topBarHeight + ElovaireSpacing.topBarToFirstContentGap
        } else {
            innerTopPadding
        },
        bottomContent = bottomContentPadding,
        detailBottom = bottomContentPadding,
    )
}

private val CompactNowPlayingHiddenRoutes = setOf(
    SETTINGS_ROUTE,
    MANAGE_PLAYLISTS_ROUTE,
    LIBRARY_FOLDERS_ROUTE,
    SERVER_SETTINGS_ROUTE,
    CHANGELOG_ROUTE,
    ABOUT_ROUTE,
    RECENTLY_ADDED_ROUTE,
    EQUALIZER_ROUTE,
    CROSSFADE_ROUTE,
    UPSCALER_ROUTE,
    AUDIOBOOK_SETTINGS_ROUTE,
    SMART_PLAYLIST_SETTINGS_ROUTE,
    NOW_PLAYING_BAR_STYLE_ROUTE,
    HOME_LAYOUT_ROUTE,
    PRIVACY_POLICY_ROUTE,
    "$ALBUM_TAG_EDITOR_ROUTE/{albumId}",
    "$AUDIOBOOK_TAG_EDITOR_ROUTE/{bookKey}",
)
