package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistEngine
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistsRouteHost(
    navState: RootNavigationState,
    state: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val smartSummaries = remember(
        state.appState.smartPlaylists,
        state.appState.library.songs,
        state.appState.favoriteSongIds,
        state.appState.songPlayCounts,
    ) {
        SmartPlaylistEngine.resolveAll(
            definitions = state.appState.smartPlaylists,
            songs = state.appState.library.songs,
            favoriteSongIds = state.appState.favoriteSongIds,
            playCounts = state.appState.songPlayCounts,
        )
    }
    PlaylistsScreen(
        playlists = state.appState.playlists,
        playlistsReady = state.appState.userDataReady,
        playlistsFailed = state.appState.userDataFailed,
        smartPlaylists = smartSummaries,
        songsById = state.libraryDerivedState.songsById,
        topPadding = padding.topContent,
        bottomPadding = padding.bottomContent,
        scrollToTopRequestVersion = navState.playlistsScrollRequestVersion,
        onRenamePlaylist = routeActions::renamePlaylist,
        onDeletePlaylists = routeActions::deletePlaylists,
        onOpenPlaylist = { playlist, origin -> routeActions.openPlaylist(playlist.id, origin) },
        onOpenSmartPlaylist = { result, origin -> routeActions.openSmartPlaylist(result.playlist.id, origin) },
    )
}

@Composable
internal fun SmartPlaylistDetailRouteHost(
    playlistId: Long?,
    state: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val playlist = state.appState.smartPlaylists.firstOrNull { it.id == playlistId }
    val scope = rememberCoroutineScope()
    SmartPlaylistDetailScreen(
        playlist = playlist,
        lookupComplete = state.appState.userDataReady,
        lookupFailed = state.appState.userDataFailed,
        songs = state.appState.library.songs,
        favoriteSongIds = state.appState.favoriteSongIds,
        songPlayCounts = state.appState.songPlayCounts,
        currentSongId = state.appState.playback.currentSong?.id,
        isCurrentSongPlaying = state.isPlaybackActuallyPlaying,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onEdit = { routeActions.openSmartPlaylistEditor(it.id) },
        onDelete = { id ->
            scope.launch {
                if (routeActions.deleteSmartPlaylist(id).await() is PlaylistMutationResult.Success) {
                    routeActions.navigateUp()
                }
            }
        },
        onPlay = { smart, songs, shuffle ->
            val queue = if (shuffle) songs.shuffled() else songs
            queue.firstOrNull()?.let { first ->
                routeActions.playback.playSongQueue(
                    song = first,
                    queue = queue,
                    sourceLabel = smart.builtInType?.let { elovaire.music.droidbeauty.app.domain.model.SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + it.name } ?: smart.name,
                )
            }
        },
        onSongSelected = { song, queue, smart ->
            val source = smart.builtInType?.let { elovaire.music.droidbeauty.app.domain.model.SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + it.name } ?: smart.name
            routeActions.playback.playSongQueue(song, queue, sourceLabel = source)
        },
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}

@Composable
internal fun SmartPlaylistEditorRouteHost(
    playlistId: Long?,
    state: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val playlist = playlistId?.let { id -> state.appState.smartPlaylists.firstOrNull { it.id == id } }
    SmartPlaylistEditorLoadingGate(
        playlistId = playlistId,
        playlistAvailable = playlist != null,
        lookupComplete = state.appState.userDataReady,
        lookupFailed = state.appState.userDataFailed,
        onBack = routeActions::navigateUp,
    ) {
        val scope = rememberCoroutineScope()
        SmartPlaylistEditorScreen(
            playlist = playlist,
            songs = state.appState.library.songs,
            favoriteSongIds = state.appState.favoriteSongIds,
            songPlayCounts = state.appState.songPlayCounts,
            bottomPadding = padding.detailBottom,
            onBack = routeActions::navigateUp,
            onSave = { smart ->
                scope.launch {
                    if (playlistId == null) {
                        when (val created = routeActions.createSmartPlaylist(smart).await()) {
                            is PlaylistMutationResult.Success -> {
                                val id = created.playlistId ?: return@launch
                                routeActions.navigateUp()
                                routeActions.openSmartPlaylist(id)
                            }
                            else -> Unit
                        }
                    } else if (routeActions.updateSmartPlaylist(smart).await() is PlaylistMutationResult.Success) {
                        routeActions.navigateUp()
                    }
                }
            },
        )
    }
}

@Composable
internal fun SmartPlaylistEditorLoadingGate(
    playlistId: Long?,
    playlistAvailable: Boolean,
    lookupComplete: Boolean,
    lookupFailed: Boolean = false,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val stateHolder = rememberSaveableStateHolder()
    if (playlistId != null && !playlistAvailable) {
        SmartPlaylistUnavailableScreen(lookupComplete = lookupComplete, lookupFailed = lookupFailed, onBack = onBack)
        return
    }
    stateHolder.SaveableStateProvider(playlistId ?: "new") { content() }
}

@Composable
internal fun PlaylistDetailRouteHost(
    playlistId: Long?,
    state: RootRouteState,
    routeActions: RootRouteActions,
    padding: RootRoutePadding,
) {
    val playlist = playlistId?.let { id -> state.appState.playlists.firstOrNull { it.id == id } }
    PlaylistDetailScreen(
        playlist = playlist,
        lookupComplete = state.appState.userDataReady,
        lookupFailed = state.appState.userDataFailed,
        libraryAuthoritative = state.appState.library.isAuthoritative && state.appState.library.errorMessage == null,
        librarySongs = state.appState.library.songs,
        songsById = state.libraryDerivedState.songsById,
        favoriteSongIds = state.appState.favoriteSongIds,
        currentSongId = state.appState.playback.currentSong?.id,
        isCurrentSongPlaying = state.isPlaybackActuallyPlaying,
        bottomPadding = padding.detailBottom,
        onBack = routeActions::navigateUp,
        onPlayPlaylist = { songs, sourceLabel ->
            songs.firstOrNull()?.let { firstSong ->
                routeActions.playback.playSongQueue(
                    song = firstSong,
                    queue = songs,
                    sourceLabel = sourceLabel,
                    sourcePlaylistId = playlist?.id,
                )
            }
        },
        onShufflePlaylist = { songs, sourceLabel ->
            val shuffledSongs = songs.shuffled()
            shuffledSongs.firstOrNull()?.let { firstSong ->
                routeActions.playback.playSongQueue(
                    song = firstSong,
                    queue = shuffledSongs,
                    sourceLabel = sourceLabel,
                    sourcePlaylistId = playlist?.id,
                )
            }
        },
        onSongSelected = { song, queue, index ->
            routeActions.playback.playSongQueue(
                song = song,
                queue = queue,
                sourceLabel = playlist?.name ?: queue.playbackSourceLabel(
                    fallbackAlbum = song.album,
                ),
                sourcePlaylistId = playlist?.id,
                startIndex = index,
            )
        },
        onUpdateSongOrder = { songIds ->
            playlistId?.let { routeActions.updatePlaylistSongOrder(it, songIds) }
                ?: CompletableDeferred(PlaylistMutationResult.InvalidInput)
        },
        onRenamePlaylist = routeActions::renamePlaylist,
        onToggleFavorite = routeActions.playlists::toggleFavorite,
    )
}
