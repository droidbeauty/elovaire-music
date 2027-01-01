package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibraryScanState
import elovaire.music.droidbeauty.app.data.library.LibraryUiState
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.PlaybackUiState
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import elovaire.music.droidbeauty.app.domain.model.NowPlayingBarStyle
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.ThemeMode

internal enum class PlayerLayerState {
    Compact,
    Expanded,
    ReturningToCompact,
}

internal fun String?.toPlayerLayerStateOrDefault(): PlayerLayerState {
    return PlayerLayerState.entries.firstOrNull { it.name == this }
        ?: PlayerLayerState.Compact
}

internal data class RootAppState(
    val library: LibraryUiState,
    val playback: PlaybackUiState,
    val themeMode: ThemeMode,
    val appLanguage: AppLanguage,
    val nowPlayingBarStyle: NowPlayingBarStyle,
    val playlists: List<Playlist>,
    val smartPlaylists: List<SmartPlaylist>,
    val favoriteSongIds: Set<Long>,
    val albumPlayCounts: Map<Long, Int>,
    val songPlayCounts: Map<Long, Int>,
    val albumCollectionLayoutModeName: String,
    val songCollectionGridEnabled: Boolean,
    val albumCollectionSortModeName: String,
    val songCollectionSortModeName: String,
    val volumeNormalizationEnabled: Boolean,
    val onlineLyricsEnabled: Boolean,
    val audiobookSettings: AudiobookSettings,
    val smartPlaylistEnabledTypes: Set<BuiltInSmartPlaylistType>,
    val smartPlaylistMaxSongs: Int,
    val userDataReady: Boolean = false,
    val userDataFailed: Boolean = false,
)

internal data class RootLibraryDerivedState(
    val songsById: Map<Long, Song>,
    val songsForAlbumId: (Long) -> List<Song>,
    val albumsById: Map<Long, Album>,
    val playlistsById: Map<Long, Playlist>,
    val recentlyAddedAlbums: List<Album>,
    val recentAlbums: List<Album>,
    val favoriteAlbums: List<Album>,
    val lastPlayedAlbum: Album?,
    val lastPlayedPlaylist: Playlist?,
)

internal data class RootSongIndexes(
    val songsById: Map<Long, Song>,
    val songsForAlbumId: (Long) -> List<Song>,
)

internal fun buildRootSongIndexes(songs: List<Song>): RootSongIndexes {
    val songsById = songs.associateBy(Song::id)
    // Only used when the album is absent from albumsById. Retain just the last fallback queue.
    val lock = Any()
    var lastAlbum: Pair<Long, List<Song>>? = null
    fun membership(albumId: Long): List<Song> = synchronized(lock) {
        lastAlbum?.let { if (it.first == albumId) return it.second }
        songs.filter { it.albumId == albumId }.also { lastAlbum = albumId to it }
    }
    return RootSongIndexes(
        songsById = songsById,
        songsForAlbumId = ::membership,
    )
}

internal fun libraryUiStateOf(
    content: LibraryContentState,
    scan: LibraryScanState,
): LibraryUiState {
    return LibraryUiState(
        permissionGranted = scan.permissionGranted,
        isLoading = scan.isLoading,
        scanProgress = scan.scanProgress,
        isAuthoritative = scan.isAuthoritative,
        songs = content.songs,
        albums = content.albums,
        audiobooks = content.audiobooks,
        contentRevision = content.contentRevision,
        removingSongIds = content.removingSongIds,
        removingAlbumIds = content.removingAlbumIds,
        errorMessage = scan.errorMessage,
    )
}

@Composable
internal fun rememberRootLibraryDerivedState(
    library: LibraryUiState,
    playback: PlaybackUiState,
    playlists: List<Playlist>,
    songPlayCounts: Map<Long, Int>,
): RootLibraryDerivedState {
    val songIndexes = remember(library.songs) { buildRootSongIndexes(library.songs) }
    val songsById = songIndexes.songsById
    val songsForAlbumId = songIndexes.songsForAlbumId
    val albumsById = remember(library.albums) { library.albums.associateBy(Album::id) }
    val playlistsById = remember(playlists) { playlists.associateBy(Playlist::id) }
    val recentlyAddedAlbums = remember(library.albums) {
        recentlyAddedAlbumsFor(library, limit = 6)
    }
    val recentAlbums = remember(albumsById, playback.recentAlbumIds) {
        recentAlbumsFor(albumsById, playback)
    }
    val lastPlayedPlaylist = remember(
        playlistsById,
        playback.lastPlayedCollectionKind,
        playback.lastPlayedCollectionId,
    ) {
        if (playback.lastPlayedCollectionKind == PlaybackCollectionKind.Playlist) {
            playback.lastPlayedCollectionId?.let(playlistsById::get)
        } else {
            null
        }
    }
    val lastPlayedAlbum = remember(
        albumsById,
        recentAlbums,
        playback.lastPlayedCollectionKind,
        playback.lastPlayedCollectionId,
    ) {
        when (playback.lastPlayedCollectionKind) {
            PlaybackCollectionKind.Album -> playback.lastPlayedCollectionId?.let(albumsById::get)
            PlaybackCollectionKind.Playlist -> null
            null -> recentAlbums.firstOrNull()
        } ?: recentAlbums.firstOrNull()
    }
    val ranked = remember(library.albums, songPlayCounts) {
        rankedFavoriteAlbums(library.albums, songPlayCounts)
    }
    val favoriteAlbums = remember(ranked, recentAlbums, recentlyAddedAlbums) {
        favoriteAlbumsFor(ranked, recentAlbums, recentlyAddedAlbums)
    }
    return remember(
        songsById,
        songsForAlbumId,
        albumsById,
        playlistsById,
        recentlyAddedAlbums,
        recentAlbums,
        favoriteAlbums,
        lastPlayedAlbum,
        lastPlayedPlaylist,
    ) {
        RootLibraryDerivedState(
            songsById = songsById,
            songsForAlbumId = songsForAlbumId,
            albumsById = albumsById,
            playlistsById = playlistsById,
            recentlyAddedAlbums = recentlyAddedAlbums,
            recentAlbums = recentAlbums,
            favoriteAlbums = favoriteAlbums,
            lastPlayedAlbum = lastPlayedAlbum,
            lastPlayedPlaylist = lastPlayedPlaylist,
        )
    }
}
