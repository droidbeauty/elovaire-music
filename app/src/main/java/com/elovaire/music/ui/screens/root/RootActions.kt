package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import elovaire.music.droidbeauty.app.data.playback.NowPlayingPlayback
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import elovaire.music.droidbeauty.app.data.playback.SleepTimerOption
import elovaire.music.droidbeauty.app.data.playback.AudiobookPlaybackContext
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.settings.FavoritesStore
import elovaire.music.droidbeauty.app.data.settings.PlaylistStore
import elovaire.music.droidbeauty.app.domain.model.ALL_SONGS_PLAYBACK_SOURCE

internal fun audiobookResumeTarget(
    songs: List<Song>,
    songIndex: Int,
    positionMs: Long,
    rewindSeconds: Int,
): Pair<Song, Long> {
    var index = songIndex
    var position = positionMs.coerceIn(0L, songs[index].durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    var remaining = rewindSeconds.coerceAtLeast(0).toLong() * 1_000L
    while (remaining > position && index > 0) {
        val previousDuration = songs[index - 1].durationMs
        if (previousDuration <= 0L) break
        remaining -= position
        index--
        position = previousDuration
    }
    return songs[index] to (position - remaining).coerceAtLeast(0L)
}

internal class RootPlaybackActions internal constructor(
    private val playbackManager: NowPlayingPlayback,
    private val songsForAlbumIdProvider: (Long) -> List<Song>,
    private val albumsByIdProvider: () -> Map<Long, Album>,
    private val openNowPlaying: (NowPlayingTransitionSnapshot?) -> Unit,
) {
    val progressState get() = playbackManager.progressState
    val nowPlayingState get() = playbackManager.nowPlayingState
    val sleepTimerState get() = playbackManager.sleepTimerState
    val audiobookProgressRevision get() = playbackManager.audiobookProgressRevision

    fun audiobookProgress(bookKey: String): AudiobookProgress? = playbackManager.audiobookProgress(bookKey)

    fun playAlbum(
        album: Album,
        shuffle: Boolean = false,
        openPlayer: Boolean = false,
    ) {
        playbackManager.playAlbum(album, shuffleEnabled = shuffle)
        if (openPlayer) {
            openNowPlaying(null)
        }
    }

    fun playPlaylist(
        playlist: Playlist,
        songs: List<Song>,
        shuffle: Boolean = false,
    ) {
        val queue = if (shuffle) songs.shuffled() else songs
        val firstSong = queue.firstOrNull() ?: return
        playbackManager.playSong(
            song = firstSong,
            collection = queue,
            sourceLabel = playlist.name,
            sourcePlaylistId = playlist.id,
        )
    }

    fun playSongFromAlbumOrSingle(song: Song) {
        val album = albumsByIdProvider()[song.albumId]
        if (album != null) {
            playbackManager.playAlbum(
                album = album,
                startSongId = song.id,
                sourceLabel = album.title,
            )
        } else {
            val albumSongs = songsForAlbumIdProvider(song.albumId)
            playbackManager.playSong(
                song = song,
                collection = albumSongs.ifEmpty { listOf(song) },
                sourceLabel = song.album,
            )
        }
    }

    fun playSongQueue(
        song: Song,
        queue: List<Song>,
        sourceLabel: String? = null,
        sourcePlaylistId: Long? = null,
        startIndex: Int? = null,
    ) {
        if (startIndex != null && queue.getOrNull(startIndex)?.id == song.id) {
            playbackManager.playSongAtIndex(queue, startIndex, sourceLabel ?: song.album, sourcePlaylistId)
            return
        }
        playbackManager.playSong(
            song = song,
            collection = queue,
            sourceLabel = sourceLabel ?: queue.playbackSourceLabel(
                fallbackAlbum = song.album,
            ),
            sourcePlaylistId = sourcePlaylistId,
        )
    }

    fun playAllSongs(
        song: Song,
        queue: List<Song>,
    ) {
        playbackManager.playSong(
            song = song,
            collection = queue,
            sourceLabel = ALL_SONGS_PLAYBACK_SOURCE,
        )
    }

    fun enqueueAlbum(album: Album) {
        album.songs.forEach(playbackManager::enqueueSong)
    }

    fun playAudiobook(
        book: Audiobook,
        part: AudiobookPart? = null,
        resume: Boolean = true,
        rewindOnResumeSeconds: Int = 0,
    ) {
        val requestedPart = part ?: book.parts.firstOrNull() ?: return
        val resumeSongId = if (resume) {
            playbackManager.audiobookResumeSongId(book.stableKey)
        } else {
            null
        }
        val selectedPart = book.parts.firstOrNull { it.song.id == resumeSongId } ?: requestedPart
        val orderedSongs = book.parts.map(AudiobookPart::song).distinctBy(Song::id)
        if (orderedSongs.isEmpty() || orderedSongs.none { it.id == selectedPart.song.id }) return
        val savedProgress = if (resume) playbackManager.audiobookProgress(book.stableKey) else null
        val resumePosition = when {
            resume && resumeSongId != null && savedProgress?.songId == selectedPart.song.id -> savedProgress.positionMs
            resume && savedProgress == null -> selectedPart.song.bookmarkMs
            else -> null
        }
        val (targetSong, targetPosition) = if (resumePosition != null) {
            audiobookResumeTarget(orderedSongs, orderedSongs.indexOfFirst { it.id == selectedPart.song.id }, resumePosition, rewindOnResumeSeconds)
        } else {
            selectedPart.song to (selectedPart.startMs?.coerceAtLeast(0L) ?: 0L)
        }
        playbackManager.playSongAtPosition(
            song = targetSong,
            collection = orderedSongs,
            positionMs = targetPosition,
            sourceLabel = book.title,
            shuffleEnabled = false,
            audiobookContext = AudiobookPlaybackContext(
                bookKey = book.stableKey,
                orderedSongIds = orderedSongs.map(Song::id),
                bookDurationMs = book.durationMs,
                orderedSongDurationsMs = orderedSongs.map(Song::durationMs),
            ),
        )
    }

    fun seekCurrentBy(deltaMs: Long) {
        val progress = playbackManager.progressState.value
        val duration = progress.durationMs.takeIf { it > 0L }
        val target = (progress.positionMs + deltaMs).coerceAtLeast(0L)
        playbackManager.seekTo(duration?.let { target.coerceAtMost(it) } ?: target)
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackManager.setPlaybackSpeed(speed)
    }

    fun setSleepTimer(option: SleepTimerOption) {
        playbackManager.setSleepTimer(option)
    }
}

internal class RootPlaylistActions internal constructor(
    private val playlistStore: PlaylistStore,
    private val favoritesStore: FavoritesStore,
) {
    fun createPlaylist(name: String): PlaylistMutationRequest = playlistStore.createPlaylist(name)

    fun createPlaylistAndAddSongs(
        name: String,
        songIds: List<Long>,
    ): PlaylistMutationRequest = playlistStore.createPlaylistWithSongs(name, songIds)

    fun addSongsToPlaylist(
        playlistId: Long,
        songIds: List<Long>,
    ): PlaylistMutationRequest = playlistStore.addSongsToPlaylist(playlistId, songIds)

    fun addAlbumToPlaylist(
        playlistId: Long,
        album: Album,
    ): PlaylistMutationRequest = addSongsToPlaylist(playlistId, album.songs.map(Song::id))

    fun setSongsFavorite(
        songIds: List<Long>,
        favorite: Boolean,
    ) {
        favoritesStore.setFavoriteSongs(songIds, favorite)
    }

    fun toggleFavorite(songId: Long) {
        favoritesStore.toggleFavoriteSong(songId)
    }
}

@Composable
internal fun rememberRootPlaybackActions(
    playbackManager: NowPlayingPlayback,
    songsForAlbumId: (Long) -> List<Song>,
    albumsById: Map<Long, Album>,
    openNowPlaying: (NowPlayingTransitionSnapshot?) -> Unit,
): RootPlaybackActions {
    return remember(playbackManager, songsForAlbumId, albumsById, openNowPlaying) {
        RootPlaybackActions(
            playbackManager = playbackManager,
            songsForAlbumIdProvider = songsForAlbumId,
            albumsByIdProvider = { albumsById },
            openNowPlaying = openNowPlaying,
        )
    }
}

@Composable
internal fun rememberRootPlaylistActions(
    playlistStore: PlaylistStore,
    favoritesStore: FavoritesStore,
): RootPlaylistActions {
    return remember(playlistStore, favoritesStore) { RootPlaylistActions(playlistStore, favoritesStore) }
}

internal fun List<Song>.playbackSourceLabel(
    fallbackAlbum: String,
): String {
    val distinctAlbums = asSequence().map { it.album }.filter { it.isNotBlank() }.distinct().take(2).toList()
    return when {
        distinctAlbums.size == 1 -> distinctAlbums.first()
        else -> ALL_SONGS_PLAYBACK_SOURCE
    }.ifBlank { fallbackAlbum }
}
