package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal fun HomeRouteHost(
    navState: RootNavigationState,
    state: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val recentIds = state.appState.playback.recentSongIds
    val songsById = state.libraryDerivedState.songsById
    HomeScreen(
        lastPlayedAlbum = state.libraryDerivedState.lastPlayedAlbum,
        lastPlayedPlaylist = state.libraryDerivedState.lastPlayedPlaylist,
        albumOfDay = rememberAlbumOfDay(state.appState.library.albums, state.appState.library.isAuthoritative),
        homeLayout = rememberHomeLayout(),
        songsById = songsById,
        recentlyAddedAlbums = state.libraryDerivedState.recentlyAddedAlbums,
        recentSongs = remember(recentIds, songsById) { recentSongsFor(recentIds, songsById) },
        favoriteAlbums = state.libraryDerivedState.favoriteAlbums,
        playbackState = state.appState.playback,
        isLibraryLoading = state.appState.library.isLoading,
        isLibraryAuthoritative = state.appState.library.isAuthoritative,
        libraryScanProgress = state.appState.library.scanProgress,
        favoriteSongIds = state.appState.favoriteSongIds,
        topPadding = padding.topContent,
        bottomPadding = padding.bottomContent,
        scrollToTopRequestVersion = navState.homeScrollRequestVersion,
        resetScrollOnColdStart = state.resetHomeScrollOnColdStart,
        playInitialReveal = state.playFirstLaunchHomeReveal,
        onInitialRevealFinished = routeActions.onInitialRevealFinished,
        onAlbumSelected = { album, origin ->
            routeActions.openAlbum(album, origin, AlbumOpenSource.HomeSection)
        },
        onPlaylistSelected = { playlist -> routeActions.openPlaylist(playlist.id) },
        onPlayAlbum = { album -> routeActions.playback.playAlbum(album) },
        onShuffleAlbum = { album -> routeActions.playback.playAlbum(album, shuffle = true) },
        onPlayPlaylist = routeActions.playback::playPlaylist,
        onShufflePlaylist = { playlist, songs ->
            routeActions.playback.playPlaylist(playlist, songs, shuffle = true)
        },
        onOpenRecentlyAdded = routeActions::openRecentlyAdded,
        onSongSelected = routeActions.playback::playSongFromAlbumOrSingle,
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}
