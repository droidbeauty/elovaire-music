package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import elovaire.music.droidbeauty.app.core.AppShortcutCommand
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun RootEffectsHost(
    composition: RootComposition,
    uiRuntime: RootUiRuntime,
    derivedState: RootLibraryDerivedState,
) {
    val playerLayerController = uiRuntime.playerLayerController
    val currentPlayerLayerController by rememberUpdatedState(playerLayerController)
    val currentComposition by rememberUpdatedState(composition)
    val currentDerivedState by rememberUpdatedState(derivedState)
    val currentUiRuntime by rememberUpdatedState(uiRuntime)
    // Leave the conflated request buffered while cold-start playback is resolving the song.
    if (playerLayerController.currentSongPresent) {
        LaunchedEffect(composition.openNowPlayingCommands) {
            composition.openNowPlayingCommands.collect {
                currentPlayerLayerController.requestOpen(null)
            }
        }
    }
    LaunchedEffect(composition.appShortcutCommands) {
        composition.appShortcutCommands.collect { command ->
            when (command) {
                AppShortcutCommand.LastPlayed -> {
                    launch {
                        snapshotFlow { currentDerivedState }.first { state ->
                            val playlist = state.lastPlayedPlaylist
                            val hasPlayablePlaylist = playlist?.songIds
                                ?.any(state.songsById::containsKey) == true
                            hasPlayablePlaylist ||
                                state.lastPlayedAlbum?.songs?.isNotEmpty() == true
                        }
                        val current = currentComposition
                        val playlist = currentDerivedState.lastPlayedPlaylist
                        val lastPlayedAlbum = currentDerivedState.lastPlayedAlbum
                            val playlistSongs = playlist?.songIds
                                ?.mapNotNull(currentDerivedState.songsById::get)
                                ?.filter { it.mediaKind == AudioMediaKind.Music }
                                .orEmpty()
                        when {
                            playlist != null && playlistSongs.isNotEmpty() -> {
                                current.playback.playSong(
                                    song = playlistSongs.first(),
                                    collection = playlistSongs,
                                    sourceLabel = playlist.name,
                                    sourcePlaylistId = playlist.id,
                                )
                            }
                            lastPlayedAlbum != null -> {
                                current.playback.playAlbum(
                                    album = lastPlayedAlbum,
                                    startSongId = null,
                                    sourceLabel = lastPlayedAlbum.title,
                                    shuffleEnabled = false,
                                    sourcePlaylistId = null,
                                )
                            }
                        }
                    }
                }
                AppShortcutCommand.Albums -> currentUiRuntime.navigateShortcut(ALBUMS_ROUTE)
                AppShortcutCommand.Playlists -> currentUiRuntime.navigateShortcut(PLAYLISTS_ROUTE)
                AppShortcutCommand.Search -> currentUiRuntime.navigateShortcut(SEARCH_ROUTE)
                AppShortcutCommand.Find -> {
                    val ui = currentUiRuntime
                    if (ui.canFindMusic()) {
                        if (ui.routeObservation.route != SEARCH_ROUTE) ui.navigateShortcut(SEARCH_ROUTE)
                        if (ui.navigationState.navController.currentDestination?.route == SEARCH_ROUTE) {
                            currentComposition.searchViewModel.value.onShowAllSongResultsChange(false)
                            ui.navigationState.focusSearchField = true
                        }
                    }
                }
            }
        }
    }
    if (playerLayerController.state == PlayerLayerState.Compact) {
        RootSystemBarEffect(darkTheme = uiRuntime.shellInputs.darkTheme)
    }
}

private fun RootUiRuntime.canFindMusic(): Boolean =
    playerLayerController.state == PlayerLayerState.Compact && routeObservation.route in TopLevelRoutes &&
        !overlayState.showTopBarMenu && !overlayState.showChangelogSheet && !overlayState.showPlaylistCreateDialog

private fun RootUiRuntime.navigateShortcut(route: String) {
    navigationState.navigateBottomTab(
        route = route,
        activeBottomRoute = routeObservation.activeBottomRoute,
        currentRoute = routeObservation.route,
    )
}
