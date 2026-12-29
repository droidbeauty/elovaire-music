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
    val books = state.appState.library.audiobooks
    val lastSongId = recentIds.firstOrNull() ?: state.appState.playback.currentSong?.id
    val lastBook = remember(books, lastSongId) {
        lastSongId?.let { id -> books.firstOrNull { book -> book.parts.any { it.song.id == id } } }
    }
    HomeScreen(
        lastPlayedBook = lastBook,
        onOpenBook = { routeActions.openAudiobook(it.stableKey) },
        onPlayBook = { book ->
            val settings = state.appState.audiobookSettings
            routeActions.playback.playAudiobook(
                book,
                resume = settings.resumePlayback,
                rewindOnResumeSeconds = if (settings.rewindOnResume) settings.rewindSeconds else 0,
            )
        },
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
